# ShizukuShell calls Shizuku.newProcess through reflection (it's private in API 13).
-keep class rikka.shizuku.Shizuku { *; }
-keep class rikka.shizuku.ShizukuRemoteProcess { *; }
