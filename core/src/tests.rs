use super::*;
struct Temp(PathBuf);
impl Temp {
    fn new(tag: &str) -> Self {
        let p = std::env::temp_dir().join(format!("duobox-{tag}-{}", std::process::id()));
        fs::create_dir(&p).unwrap();
        Self(p)
    }
}
impl Drop for Temp {
    fn drop(&mut self) {
        let _ = fs::remove_dir_all(&self.0);
    }
}
fn ok(_: u64, _: u64) -> bool {
    true
}
#[test]
fn roundtrip() -> Result<()> {
    let temp = Temp::new("zip");
    let base = &temp.0;
    fs::create_dir_all(base.join("客戶 01/空"))?;
    fs::write(base.join("客戶 01/名單.csv"), "新資料\n".repeat(98000))?;
    fs::write(base.join("🎬.mp4"), [0, 255, 255, 40])?;
    let zip = base.join("輸出.zip");
    pack(base, "客戶 01\n🎬.mp4", &zip, false, &mut ok)?;
    assert!(zip.metadata()?.len() < 20000);
    extract(&zip, &base.join("unpack"), EXPANDED, &mut ok)?;
    pack(base, "客戶 01\n🎬.mp4", &base.join("copy"), true, &mut ok)?;
    for loc in ["unpack", "copy"] {
        let folder = base.join(loc);
        assert!(folder.join("客戶 01/空").is_dir());
        for name in ["客戶 01/名單.csv", "🎬.mp4"] {
            assert_eq!(fs::read(folder.join(name))?, fs::read(base.join(name))?);
        }
    }
    Ok(())
}
#[test]
fn traversal_and_bidi() {
    for name in [
        "../a",
        "./a",
        "/path",
        "x//b",
        "a/../x",
        "c:/test",
        "a\\b",
        "a\u{202e}exe",
        "\0",
        "a\nb",
        "a/b/..",
        "",
    ] {
        assert!(safe_path(name).is_err(), "{name}");
    }
}
#[test]
fn links_and_unsafe_archives() -> Result<()> {
    let t = Temp::new("unsafe");
    for (i, name) in ["../outside", "bad\\name", "link"].iter().enumerate() {
        let p = t.0.join(format!("{i}.zip"));
        let mut z = ZipWriter::new(File::create(&p)?);
        if i == 2 {
            z.add_symlink(*name, "../../x", SimpleFileOptions::default())?;
        } else {
            z.start_file(*name, SimpleFileOptions::default())?;
            z.write_all(b"bad")?;
        }
        z.finish()?;
        let out = t.0.join("unpack");
        assert!(extract(&p, &out, EXPANDED, &mut ok).is_err());
        assert!(!out.exists());
    }
    Ok(())
}
#[test]
fn limits_cancel_and_exclusive_creation() -> Result<()> {
    let t = Temp::new("limits");
    let p = &t.0;
    fs::write(p.join("f"), vec![42; CHUNK * 4])?;
    let z = p.join("x.zip");
    pack(p, "f", &z, false, &mut ok)?;
    assert!(pack(p, "f", &z, false, &mut ok).is_err());
    assert!(extract(&z, &p.join("small"), 100, &mut ok).is_err());
    assert!(!p.join("small").exists());
    assert!(extract(&z, &p.join("stop"), EXPANDED, &mut |n, _| n < CHUNK as u64).is_err());
    assert!(pack(p, "../f", &p.join("x"), true, &mut ok).is_err());
    Ok(())
}
#[test]
fn truncated_and_corrupt() -> Result<()> {
    let t = Temp::new("crc");
    let p = &t.0;
    let z = p.join("x.zip");
    fs::write(&z, b"truncated")?;
    assert!(extract(&z, &p.join("out"), 100, &mut ok).is_err());
    let mut dest = Vec::new();
    assert!(transfer(b"extra".as_slice(), &mut dest, 3, &mut 0, 3, &mut ok).is_err());
    assert!(dest.is_empty());
    assert!(transfer(b"short".as_slice(), &mut dest, 8, &mut 0, 8, &mut ok).is_err());
    fs::remove_file(&z)?;
    fs::write(p.join("f.mp4"), b"1234567890")?;
    pack(p, "f.mp4", &z, false, &mut ok)?;
    let mut raw = fs::read(&z)?;
    let pos = raw.windows(10).position(|s| s == b"1234567890").unwrap();
    raw[pos] ^= 1;
    fs::write(&z, raw)?;
    assert!(extract(&z, &p.join("crc"), 100, &mut ok).is_err());
    Ok(())
}
