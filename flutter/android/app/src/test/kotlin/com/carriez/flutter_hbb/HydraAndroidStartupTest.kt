package com.carriez.flutter_hbb

import android.content.ContextWrapper
import org.junit.Test

class HydraAndroidStartupTest {
    @Test
    fun wireGuardConstructorDoesNotReadApplicationContext() {
        HydraWireGuard(ContextWrapper(null))
    }

    @Test
    fun biometricConstructorDoesNotReadSharedPreferences() {
        HydraBiometric(ContextWrapper(null))
    }
}
