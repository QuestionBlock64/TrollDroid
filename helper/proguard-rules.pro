-keep class com.trolldroid.helper.server.HelperServer {
    public static void main(java.lang.String[]);
}
-keep class com.trolldroid.helper.adb.PairingContext { *; }
-keepclasseswithmembernames class * { native <methods>; }
-keep class com.trolldroid.helper.server.TrollHelperBinder { *; }
-keep class com.trolldroid.common.ipc.ITrollHelperService { *; }
-keep class com.trolldroid.common.ipc.ITrollHelperService$* { *; }
-keep class com.trolldroid.common.ipc.CommandResult { *; }
-keep class com.trolldroid.common.ipc.CommandResult$* { *; }
