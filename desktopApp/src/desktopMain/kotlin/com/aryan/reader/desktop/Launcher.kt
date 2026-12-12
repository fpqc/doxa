package com.aryan.reader.desktop

fun main() {
    importEpistemeDesktopData()
    if (currentDesktopPlatform().os == DesktopOperatingSystem.MACOS) {
        DesktopSwtBrowserEventLoop.runMacOsEventLoop {
            Thread(
                {
                    val startupSplash = DesktopStartupSplash.show()
                    launchEpistemeDesktopApplication(startupSplash)
                },
                "Doxa Compose UI"
            ).start()
        }
    } else {
        val startupSplash = DesktopStartupSplash.show()
        launchEpistemeDesktopApplication(startupSplash)
    }
}
