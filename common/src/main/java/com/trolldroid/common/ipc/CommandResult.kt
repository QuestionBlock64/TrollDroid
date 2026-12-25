package com.trolldroid.common.ipc

import android.os.Parcel
import android.os.Parcelable

data class CommandResult(val exitCode: Int, val stdout: String, val stderr: String) : Parcelable {
    val isSuccess: Boolean get() = exitCode == 0

    override fun describeContents(): Int = 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeInt(exitCode)
        dest.writeString(stdout)
        dest.writeString(stderr)
    }

    companion object {
        @JvmField
        val CREATOR = object : Parcelable.Creator<CommandResult> {
            override fun createFromParcel(source: Parcel) = CommandResult(
                source.readInt(),
                source.readString().orEmpty(),
                source.readString().orEmpty()
            )

            override fun newArray(size: Int) = arrayOfNulls<CommandResult>(size)
        }
    }
}
