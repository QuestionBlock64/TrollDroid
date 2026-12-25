package com.trolldroid.common.ipc;

import android.os.ParcelFileDescriptor;
import com.trolldroid.common.ipc.CommandResult;

interface ITrollHelperService {
    int getUid();
    int getVersion();
    boolean isAlive();
    CommandResult execShell(String command);
    CommandResult restartSystemUi();
    CommandResult installApk(in ParcelFileDescriptor apk, long size);
}
