package com.xnotes.pen

import android.content.Context

class InfiniteSurfaceAttachDeviceTest : InfiniteSurfaceAttachContract() {
    override fun runOnMain(block: (Context) -> Unit) {
        val runner = PenTestRunner.instance
        var failure: Throwable? = null
        runner.runOnMainSync {
            try { block(runner.targetContext) } catch (t: Throwable) { failure = t }
        }
        failure?.let { throw it }
    }
}
