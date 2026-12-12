package com.rex.rexy

import android.os.Bundle
import androidx.test.runner.AndroidJUnitRunner

class IsolatedInstrumentationRunner : AndroidJUnitRunner() {
    override fun onCreate(arguments: Bundle?) {
        check(
            targetContext.packageName == "com.rex.rexy.instrumented" &&
                context.packageName == "com.rex.rexy.instrumented.test"
        ) { "Rexy instrumentation requires the isolated app and test packages." }
        super.onCreate(arguments)
    }
}
