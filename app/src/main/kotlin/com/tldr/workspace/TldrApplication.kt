package com.tldr.workspace

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/** Owns the application's dependency graph. */
@HiltAndroidApp
class TldrApplication : Application()
