# Keep Shizuku UserService and AIDL interface if minification is enabled later
-keep class com.kabukabu.balancebar.shizuku.BalanceUserService {
    public <init>(...);
    *;
}
-keep interface com.kabukabu.balancebar.IBalanceService { *; }
-keep class com.kabukabu.balancebar.IBalanceService$Stub { *; }
-keep class com.kabukabu.balancebar.IBalanceService$Default { *; }
-keep class rikka.shizuku.** { *; }
