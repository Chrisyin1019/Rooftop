// SPDX-License-Identifier: GPL-3.0-only
package tw.chris.duobox;
import android.os.ParcelFileDescriptor;

interface IHub {
    boolean enabled();
    void configure(boolean active);
    String[] entries(String after);
    ParcelFileDescriptor read(String id);
    boolean consume(String id);
}
