package com.argent.terminal

import java.awt.GraphicsEnvironment
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.TrayIcon
import javax.imageio.ImageIO

internal object TerminalNotifier {
    private var tray: TrayIcon? = null
    private var attempted = false

    @Synchronized
    fun notify(notice: TerminalNotice) {
        val icon = runCatching { ensureTray() }.getOrNull()
        if (icon != null) {
            runCatching { icon.displayMessage(notice.title, notice.message, TrayIcon.MessageType.INFO) }
        } else {
            runCatching { Toolkit.getDefaultToolkit().beep() }
        }
    }

    @Synchronized
    fun dispose() {
        tray?.let { runCatching { SystemTray.getSystemTray().remove(it) } }
        tray = null
        attempted = false
    }

    private fun ensureTray(): TrayIcon? {
        if (attempted) return tray
        attempted = true
        if (GraphicsEnvironment.isHeadless() || !SystemTray.isSupported()) return null
        val image = TerminalNotifier::class.java.getResourceAsStream("/argent-icon.png")?.use { ImageIO.read(it) } ?: return null
        val icon = TrayIcon(image, "ARGENT").apply { isImageAutoSize = true }
        SystemTray.getSystemTray().add(icon)
        tray = icon
        return icon
    }
}
