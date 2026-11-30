package com.xnotes.sync.gdrive

import androidx.compose.runtime.Composable
import com.xnotes.sync.CloudService

// F-Droid stand-in: Google sign-in needs non-free Play Services, so this build has no Google Drive.

val flavorCloudServices: List<CloudService> = emptyList()

@Composable
@Suppress("UNUSED_PARAMETER")
fun FlavorSignIn(service: CloudService, onBack: () -> Unit, onSignedIn: () -> Unit) = Unit
