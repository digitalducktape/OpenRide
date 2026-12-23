@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.digitalducktape.openride.core.ride

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import androidx.activity.result.contract.ActivityResultContracts
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.digitalducktape.openride.core.data.InMemoryDatabaseRule
import dev.digitalducktape.openride.core.data.Profile
import dev.digitalducktape.openride.core.data.ProfileRepository
import dev.digitalducktape.openride.core.data.RideRepository
import dev.digitalducktape.openride.core.telemetry.DiscardReason
import dev.digitalducktape.openride.core.telemetry.RideEntry
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows

@RunWith(AndroidJUnit4::class)
class RideSessionManagerLifecycleTest {

    @get:Rule val database = InMemoryDatabaseRule()
    private val db get() = database.db
    private lateinit var rideRepository: RideRepository
    private var profileId: Long = 0L
    private lateinit var fakeBikeDataSource: FakeBikeDataSource

    @Before
    fun setUp() = runTest {
        rideRepository = RideRepository(db, db.rideDao())
        profileId = ProfileRepository(db.profileDao()).createProfile(
            Profile(name = "Jim", avatarEmoji = "🚴", avatarColor = 0xFF00AAFF.toInt(), weightKg = 80.0, ftp = 220),
        )
        fakeBikeDataSource = FakeBikeDataSource()
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences(RideLifecyclePermissionHelper.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun `emits ACTIVE, PAUSED, ACTIVE, FINISHED with consistent rideId and handles auto-pause transitions`() = runTest {
        val events = mutableListOf<Pair<RideLifecycleSignal, Int>>()
        val manager = RideSessionManager(
            bikeDataSource = fakeBikeDataSource,
            rideRepository = rideRepository,
            scope = backgroundScope,
            onLifecycleEvent = { signal, rideId -> events += signal to rideId },
            epochMillisProvider = { 1_700_000_000_000L },
        )

        fakeBikeDataSource.setMetrics(cadenceRpm = 85, resistancePercent = 40, powerWatts = 160, speedMph = 18.0)
        assertTrue(manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false))
        advanceTimeBy(3_000)
        runCurrent()

        // Freewheel auto-pause must NOT emit a manual PAUSED lifecycle signal
        fakeBikeDataSource.setMetrics(cadenceRpm = 0, resistancePercent = 40, powerWatts = 0, speedMph = 0.0)
        advanceTimeBy(5_000)
        runCurrent()
        assertTrue(manager.autoPaused.value)
        assertEquals(listOf(RideLifecycleSignal.ACTIVE to 1_700_000_000), events)

        // Manual resume from auto-pause should not emit a duplicate ACTIVE
        manager.resume()
        assertEquals(listOf(RideLifecycleSignal.ACTIVE to 1_700_000_000), events)

        // Auto-pause upgraded to manual pause() MUST emit PAUSED, and subsequent resume() MUST emit ACTIVE
        fakeBikeDataSource.setMetrics(cadenceRpm = 85, resistancePercent = 40, powerWatts = 160, speedMph = 18.0)
        advanceTimeBy(2_000)
        runCurrent()
        fakeBikeDataSource.setMetrics(cadenceRpm = 0, resistancePercent = 40, powerWatts = 0, speedMph = 0.0)
        advanceTimeBy(5_000)
        runCurrent()
        assertTrue(manager.autoPaused.value)
        manager.pause()
        manager.resume()

        // Finish from active, and confirm discard() after stop() emits nothing
        val saved = manager.stop()
        assertNotNull(saved)
        manager.discard(DiscardReason.TOO_SHORT)

        assertEquals(
            listOf(
                RideLifecycleSignal.ACTIVE to 1_700_000_000,
                RideLifecycleSignal.PAUSED to 1_700_000_000,
                RideLifecycleSignal.ACTIVE to 1_700_000_000,
                RideLifecycleSignal.FINISHED to 1_700_000_000,
            ),
            events,
        )
    }

    @Test
    fun `emits DISCARDED, ignores idle discard, isolates sink failures, and gives distinct rideIds`() = runTest {
        val events = mutableListOf<Pair<RideLifecycleSignal, Int>>()
        val manager = RideSessionManager(
            bikeDataSource = fakeBikeDataSource,
            rideRepository = rideRepository,
            scope = backgroundScope,
            onLifecycleEvent = { signal, rideId ->
                events += signal to rideId
                if (signal == RideLifecycleSignal.DISCARDED) throw RuntimeException("boom")
            },
            epochMillisProvider = { 1_700_000_123_000L },
        )

        // Idle discard is a no-op
        manager.discard(DiscardReason.TOO_SHORT)
        assertTrue(events.isEmpty())

        assertTrue(manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false))
        manager.discard(DiscardReason.TOO_SHORT)
        assertEquals(RideSessionState.Idle, manager.state.value)

        // Second ride starting in the same wall-clock second gets a distinct rideId
        assertTrue(manager.start(profileId, entry = RideEntry.HOME_QUICK_START, route = false))
        manager.discard(DiscardReason.TOO_SHORT)

        assertEquals(
            listOf(
                RideLifecycleSignal.ACTIVE to 1_700_000_123,
                RideLifecycleSignal.DISCARDED to 1_700_000_123,
                RideLifecycleSignal.ACTIVE to 1_700_000_124,
                RideLifecycleSignal.DISCARDED to 1_700_000_124,
            ),
            events,
        )
    }

    @Test
    fun `broadcaster skips broadcast without permission and sends targeted intent when granted`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowApp = Shadows.shadowOf(app)
        shadowApp.clearBroadcastIntents()

        val broadcaster = AndroidRideLifecycleBroadcaster(app)
        broadcaster.onLifecycle(RideLifecycleSignal.FINISHED, 42)
        assertTrue(shadowApp.broadcastIntents.isEmpty())

        shadowApp.grantPermissions(AndroidRideLifecycleBroadcaster.PERMISSION_PUBLISH_RIDE_LIFECYCLE)
        broadcaster.onLifecycle(RideLifecycleSignal.FINISHED, 42)

        assertEquals(1, shadowApp.broadcastIntents.size)
        val intent = shadowApp.broadcastIntents.single()
        assertEquals(AndroidRideLifecycleBroadcaster.ACTION_RIDE_LIFECYCLE, intent.action)
        assertEquals(AndroidRideLifecycleBroadcaster.GRUPETTO_PACKAGE, intent.`package`)
        assertEquals("FINISHED", intent.getStringExtra(AndroidRideLifecycleBroadcaster.EXTRA_STATE))
        assertEquals(42, intent.getIntExtra(AndroidRideLifecycleBroadcaster.EXTRA_RIDE_ID, -1))
        assertEquals(
            AndroidRideLifecycleBroadcaster.SOURCE_OPENRIDE,
            intent.getStringExtra(AndroidRideLifecycleBroadcaster.EXTRA_SOURCE),
        )
    }

    @Test
    fun `permission helper handles install order, spoofed or normal permissions, idle guard, and Grupetto reinstall`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowPm = Shadows.shadowOf(app.packageManager)

        // 1. Grupetto not installed yet: returns null and does not burn the prompt
        assertNull(RideLifecyclePermissionHelper.grupettoInstallTimeIfPromptNeeded(app, isIdle = true))

        // 2. Unrelated package defining the same permission name is ignored
        shadowPm.addPermissionInfo(
            PermissionInfo().apply {
                name = AndroidRideLifecycleBroadcaster.PERMISSION_PUBLISH_RIDE_LIFECYCLE
                packageName = "com.example.spoof"
                protectionLevel = PermissionInfo.PROTECTION_DANGEROUS
            },
        )
        assertNull(RideLifecyclePermissionHelper.grupettoInstallTimeIfPromptNeeded(app, isIdle = true))

        // 3. Normal protection level does not need a runtime prompt
        shadowPm.installPackage(
            PackageInfo().apply {
                packageName = AndroidRideLifecycleBroadcaster.GRUPETTO_PACKAGE
                firstInstallTime = 1_000L
            },
        )
        shadowPm.addPermissionInfo(
            PermissionInfo().apply {
                name = AndroidRideLifecycleBroadcaster.PERMISSION_PUBLISH_RIDE_LIFECYCLE
                packageName = AndroidRideLifecycleBroadcaster.GRUPETTO_PACKAGE
                protectionLevel = PermissionInfo.PROTECTION_NORMAL
            },
        )
        assertNull(RideLifecyclePermissionHelper.grupettoInstallTimeIfPromptNeeded(app, isIdle = true))

        // 4. Grupetto v0.0.81+ installed later with dangerous permission:
        // blocked when not idle (active/paused/summary), returns installTime when idle, suppressed after recordPrompted
        shadowPm.addPermissionInfo(
            PermissionInfo().apply {
                name = AndroidRideLifecycleBroadcaster.PERMISSION_PUBLISH_RIDE_LIFECYCLE
                packageName = AndroidRideLifecycleBroadcaster.GRUPETTO_PACKAGE
                protectionLevel = PermissionInfo.PROTECTION_DANGEROUS
            },
        )
        assertNull(RideLifecyclePermissionHelper.grupettoInstallTimeIfPromptNeeded(app, isIdle = false))
        assertEquals(1_000L, RideLifecyclePermissionHelper.grupettoInstallTimeIfPromptNeeded(app, isIdle = true))
        RideLifecyclePermissionHelper.recordPrompted(app, 1_000L)
        assertNull(RideLifecyclePermissionHelper.grupettoInstallTimeIfPromptNeeded(app, isIdle = true))

        // 5. Reinstalling Grupetto changes firstInstallTime (and revokes grant), re-arming the one-time prompt
        shadowPm.installPackage(
            PackageInfo().apply {
                packageName = AndroidRideLifecycleBroadcaster.GRUPETTO_PACKAGE
                firstInstallTime = 2_000L
            },
        )
        assertEquals(2_000L, RideLifecyclePermissionHelper.grupettoInstallTimeIfPromptNeeded(app, isIdle = true))
    }

    @Test
    fun `a permission dialog that was covered does not count as answered`() {
        val permission = AndroidRideLifecycleBroadcaster.PERMISSION_PUBLISH_RIDE_LIFECYCLE
        fun answers(permissions: Array<String>, grants: IntArray) =
            ActivityResultContracts.RequestMultiplePermissions().parseResult(
                Activity.RESULT_OK,
                Intent()
                    .putExtra(ActivityResultContracts.RequestMultiplePermissions.EXTRA_PERMISSIONS, permissions)
                    .putExtra(ActivityResultContracts.RequestMultiplePermissions.EXTRA_PERMISSION_GRANT_RESULTS, grants),
            )

        assertFalse(RideLifecyclePermissionHelper.wasAnswered(answers(emptyArray(), intArrayOf())))
        assertTrue(RideLifecyclePermissionHelper.wasAnswered(answers(arrayOf(permission), intArrayOf(PackageManager.PERMISSION_DENIED))))
        assertTrue(RideLifecyclePermissionHelper.wasAnswered(answers(arrayOf(permission), intArrayOf(PackageManager.PERMISSION_GRANTED))))
    }

    @Test
    fun `permission helper skips prompt when permission is already granted`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowApp = Shadows.shadowOf(app)
        val shadowPm = Shadows.shadowOf(app.packageManager)

        shadowPm.installPackage(
            PackageInfo().apply {
                packageName = AndroidRideLifecycleBroadcaster.GRUPETTO_PACKAGE
                firstInstallTime = 1_000L
            },
        )
        shadowPm.addPermissionInfo(
            PermissionInfo().apply {
                name = AndroidRideLifecycleBroadcaster.PERMISSION_PUBLISH_RIDE_LIFECYCLE
                packageName = AndroidRideLifecycleBroadcaster.GRUPETTO_PACKAGE
                protectionLevel = PermissionInfo.PROTECTION_DANGEROUS
            },
        )
        shadowApp.grantPermissions(AndroidRideLifecycleBroadcaster.PERMISSION_PUBLISH_RIDE_LIFECYCLE)

        assertNull(RideLifecyclePermissionHelper.grupettoInstallTimeIfPromptNeeded(app, isIdle = true))
    }
}
