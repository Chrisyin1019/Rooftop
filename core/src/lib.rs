// SPDX-License-Identifier: GPL-3.0-only
//! Local filesystem engine. All outputs are built in an unpublished staging
//! directory owned by the Android caller. Only that caller can commit a batch.
use std::{
    fs::{self, File},
    io::{self, BufReader, BufWriter, Read, Seek, SeekFrom, Write},
    path::{Path, PathBuf},
};
use zip::{write::SimpleFileOptions, CompressionMethod, ZipArchive, ZipWriter};

const ITEMS: usize = 10_000;
const EXPANDED: u64 = 8 << 30;
const CHUNK: usize = 128 << 10;
type Result<T> = io::Result<T>;
type Tick<'a> = dyn FnMut(u64, u64) -> bool + 'a;

fn bad(msg: &'static str) -> io::Error {
    io::Error::new(io::ErrorKind::InvalidData, msg)
}

fn normal(name: &str) -> Result<()> {
    if name.is_empty()
        || name.len() > 255
        || matches!(name, "." | "..")
        || name.contains(['/', '\\', ':'])
        || name
            .chars()
            .any(|c| c.is_control() || matches!(c,'\u{202a}'..='\u{202e}'|'\u{2066}'..='\u{2069}'))
    {
        return Err(bad("檔名或路徑不安全"));
    }
    Ok(())
}

fn safe_path(name: &str) -> Result<&str> {
    let path = name.strip_suffix('/').unwrap_or(name);
    if path.len() > 2048 || path.split('/').count() > 32 {
        return Err(bad("資料夾層數或長度超出限制"));
    }
    for part in path.split('/') {
        normal(part)?;
    }
    Ok(path)
}
fn check(progress: &mut Tick, done: u64, total: u64) -> Result<()> {
    if !progress(done, total) {
        return Err(io::Error::other("已取消"));
    }
    Ok(())
}

fn transfer(
    mut input: impl Read,
    mut out: impl Write,
    expected: u64,
    done: &mut u64,
    total: u64,
    progress: &mut Tick,
) -> Result<()> {
    let mut buf = vec![0; CHUNK];
    let mut left = expected;
    loop {
        check(progress, *done, total)?;
        let n = input.read(&mut buf)?;
        if n == 0 {
            break;
        }
        left = left
            .checked_sub(n as u64)
            .ok_or_else(|| bad("資料大於宣告大小"))?;
        out.write_all(&buf[..n])?;
        *done += n as u64;
    }
    if left != 0 {
        return Err(bad("資料不完整"));
    }
    out.flush()
}

struct Entry {
    path: PathBuf,
    name: String,
    dir: bool,
    bytes: u64,
}

fn collect(base: &Path, name: String, entries: &mut Vec<Entry>, progress: &mut Tick) -> Result<()> {
    check(progress, 0, 0)?;
    safe_path(&name)?;
    if entries.len() >= ITEMS {
        return Err(bad("一次最多處理 10,000 項"));
    }
    let path = base.join(&name);
    let m = path.symlink_metadata()?;
    if !m.is_file() && !m.is_dir() {
        return Err(bad("不支援連結或特殊檔案"));
    }
    entries.push(Entry {
        path: path.clone(),
        name: name.clone(),
        dir: m.is_dir(),
        bytes: if m.is_dir() { 0 } else { m.len() },
    });
    if m.is_dir() {
        for child in fs::read_dir(path)? {
            let part = child?
                .file_name()
                .into_string()
                .map_err(|_| bad("無效的檔名"))?;
            normal(&part)?;
            collect(base, format!("{name}/{part}"), entries, progress)?;
        }
    }
    Ok(())
}

fn pack(base: &Path, names: &str, out: &Path, duplicate: bool, progress: &mut Tick) -> Result<()> {
    let mut entries = Vec::new();
    for name in names.split('\n') {
        normal(name)?;
        collect(base, name.to_owned(), &mut entries, progress)?;
    }
    let total = entries.iter().map(|e| e.bytes).sum::<u64>();
    let mut done = 0;
    if duplicate {
        fs::create_dir(out)?;
        for entry in entries {
            check(progress, done, total)?;
            let target = out.join(entry.name);
            if entry.dir {
                fs::create_dir(target)?;
            } else {
                transfer(
                    File::open(entry.path)?,
                    File::create_new(target)?,
                    entry.bytes,
                    &mut done,
                    total,
                    progress,
                )?;
            }
        }
        return Ok(());
    }
    let mut zip = ZipWriter::new(BufWriter::new(File::create_new(out)?));
    for e in entries {
        check(progress, done, total)?;
        let opts = SimpleFileOptions::default().large_file(e.bytes >= 0xffff0000);
        if e.dir {
            zip.add_directory(e.name, opts)?;
            continue;
        }
        let ext = e.name.rsplit('.').next().unwrap_or("").to_ascii_lowercase();
        let options = if matches!(
            ext.as_str(),
            "jpg"
                | "jpeg"
                | "png"
                | "mp4"
                | "webp"
                | "mp3"
                | "heic"
                | "zip"
                | "mkv"
                | "mov"
                | "7z"
                | "avi"
                | "m4a"
        ) {
            opts.compression_method(CompressionMethod::Stored)
        } else {
            opts.compression_method(CompressionMethod::Deflated)
                .compression_level(Some(5))
        };
        zip.start_file(e.name, options)?;
        transfer(
            File::open(e.path)?,
            &mut zip,
            e.bytes,
            &mut done,
            total,
            progress,
        )?;
    }
    zip.finish()?.flush()
}

// Bound central directory reads before trusting any uncompressed sizes.
struct IndexReader {
    file: BufReader<File>,
    remaining: std::rc::Rc<std::cell::Cell<u64>>,
}
impl Read for IndexReader {
    fn read(&mut self, buf: &mut [u8]) -> Result<usize> {
        if self.remaining.get() == 0 {
            return Err(bad("ZIP 目錄過大"));
        }
        let n = self.file.read(buf)?;
        self.remaining
            .set(self.remaining.get().saturating_sub(n as u64));
        Ok(n)
    }
}
impl Seek for IndexReader {
    fn seek(&mut self, pos: SeekFrom) -> Result<u64> {
        self.file.seek(pos)
    }
}
fn extract(input: &Path, out: &Path, available: u64, progress: &mut Tick) -> Result<()> {
    let budget = std::rc::Rc::new(std::cell::Cell::new(12u64 << 20));
    let mut zip = ZipArchive::new(IndexReader {
        file: BufReader::new(File::open(input)?),
        remaining: budget.clone(),
    })?;
    if zip.len() > ITEMS {
        return Err(bad("ZIP 超過 10,000 項"));
    }
    if zip.is_empty() {
        return Err(bad("ZIP 為空"));
    }
    budget.set(u64::MAX);
    let mut total = 0u64;
    for i in 0..zip.len() {
        check(progress, 0, 0)?;
        let f = zip.by_index_raw(i)?;
        if f.is_symlink() || f.encrypted() || f.enclosed_name().is_none() {
            return Err(bad("ZIP 含連結、加密檔或不安全的路徑"));
        }
        safe_path(f.name())?;
        total = total
            .checked_add(f.size())
            .ok_or_else(|| bad("無效的大小"))?;
        if total > EXPANDED {
            return Err(bad("解壓縮後超過 8 GiB"));
        }
        if total > available {
            return Err(bad("可用空間不足"));
        }
    }
    fs::create_dir(out)?;
    let mut done = 0;
    for i in 0..zip.len() {
        check(progress, done, total)?;
        let f = zip.by_index(i)?;
        let path = out.join(safe_path(f.name())?);
        if f.is_dir() {
            fs::create_dir_all(path)?;
            continue;
        }
        fs::create_dir_all(path.parent().ok_or_else(|| bad("無效的路徑"))?)?;
        let count = f.size();
        transfer(
            f,
            File::create_new(path)?,
            count,
            &mut done,
            total,
            progress,
        )?;
    }
    Ok(())
}

use jni::{
    objects::{JObject, JString, JValue},
    sys::jstring,
    JNIEnv,
};
#[no_mangle]
pub extern "system" fn Java_tw_chris_duobox_Native_run(
    mut env: JNIEnv,
    _this: JObject,
    mode: i32,
    base: JString,
    names: JString,
    output: JString,
    available: i64,
    listener: JObject,
) -> jstring {
    let job = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| -> Result<()> {
        let mut read = |s: &JString| {
            env.get_string(s)
                .map(String::from)
                .map_err(|_| bad("無法讀取檔名"))
        };
        let base = PathBuf::from(read(&base)?);
        let names = read(&names)?;
        let out = PathBuf::from(read(&output)?);
        let mut tick = |done: u64, total: u64| {
            env.call_method(
                &listener,
                "update",
                "(JJ)Z",
                &[JValue::Long(done as i64), JValue::Long(total as i64)],
            )
            .and_then(|v| v.z())
            .unwrap_or(false)
        };
        match mode {
            0 | 1 => pack(&base, &names, &out, mode == 1, &mut tick),
            2 => {
                normal(&names)?;
                extract(&base.join(names), &out, available.max(0) as u64, &mut tick)
            }
            _ => Err(bad("未知操作")),
        }
    }));
    let message = match job {
        Ok(Ok(())) => return std::ptr::null_mut(),
        Ok(Err(e)) if e.raw_os_error() == Some(28) => "可用空間不足".to_owned(),
        Ok(Err(e)) if e.to_string().chars().any(|ch| ch as u32 >= 0x4e00) => e.to_string(),
        _ => "處理失敗，請檢查檔案、ZIP 格式與可用空間".to_owned(),
    };
    env.new_string(message)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[cfg(test)]
mod tests;
