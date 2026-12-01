// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    id("com.google.gms.google-services") version "4.6.0" apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// Interactive two-device Appium tests; the window accepts the password and keeps results visible.
tasks.register<Exec>("notificationE2E") {
    group = "verification"
    description = "Open the two-device notification and Direct Reply tests"
    workingDir(rootDir)
    val launcher = rootDir.resolve("Otomatik-Testi-Baslat.cmd").absolutePath.replace("'", "''")
    val projectFolder = rootDir.absolutePath.replace("'", "''")
    commandLine(
        "powershell.exe", "-NoLogo", "-NoProfile", "-Command",
        "\$process = Start-Process -FilePath '$launcher' -WorkingDirectory '$projectFolder' -WindowStyle Normal -Wait -PassThru; exit \$process.ExitCode"
    )
}