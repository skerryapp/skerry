package dev.nfckey.applock

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DrivingAskTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val prefs get() = app.getSharedPreferences("app", Context.MODE_PRIVATE)
    private fun drives() = Repo.state.value.let { s ->
        val now = SteadyClock.now()
        s.copy(keys = listOf(Key("k", "Fridge", "")), driving = s.driving.copy(allowed = setOf("maps"))).connect(setOf(ANDROID_AUTO), now, Repo.zone()).reconcile(now, Repo.zone()).locked
    }

    @Test fun aNewPhoneNeverLocksInTheCarUntilAsked() {
        assertFalse(Repo.state.value.drivingOn(SteadyClock.now())); assertFalse(drives())
        Repo.init(app); assertFalse("also after a restart", drives())
        Repo.edit { it.copy(drivingOffUntil = 0) }; Repo.init(app); assertTrue(drives())
    }

    @Test fun anUpdateLeavesDrivingAsItWas() {
        val car = Car("AA:BB", "My car", DRIVING)
        for (off in listOf(0L, FOREVER)) {
            val old = State(drivingOffUntil = off, drivingFilled = true, cars = listOf(car)).toJson()
            prefs.edit().putString("state", old).commit(); Repo.init(app)
            assertEquals(off, Repo.state.value.drivingOffUntil); assertEquals(listOf(car), Repo.state.value.drivingCars); assertEquals(off == 0L, drives())
        }
    }
}
