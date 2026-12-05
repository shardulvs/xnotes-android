package com.xnotes.platform.sync

/**
 * The Google Cloud OAuth client xnotes signs in as: a "Desktop app" client, the one kind Google still
 * lets a sign-in return to on the device's loopback address without its own SDK. These values are not
 * secret (Google treats an installed app as a public client), and every build carries the same ones,
 * F-Droid's included, so its bytes match the released APK. Empty until the project is set up, which
 * leaves Connect explaining that this build has no Drive client.
 */
object DriveConfig {
    const val CLIENT_ID = ""
    const val CLIENT_SECRET = ""

    val configured: Boolean get() = CLIENT_ID.isNotBlank()
}
