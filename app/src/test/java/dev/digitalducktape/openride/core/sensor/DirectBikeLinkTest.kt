package dev.digitalducktape.openride.core.sensor

import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowBuild

/** Which way each bike's board is read. */
@RunWith(AndroidJUnit4::class)
class DirectBikeLinkTest {
    private val model = Build.MODEL

    private fun linkOn(model: String): BikeBoardLink? {
        ShadowBuild.setModel(model)
        return DirectBikeDataSource.linkFor(ApplicationProvider.getApplicationContext<Context>()) { false }
    }

    @After
    fun tearDown() = ShadowBuild.setModel(model)

    @Test
    fun `an original Bike whose board goes silent can use the workout service's numbers`() {
        for (model in listOf("PLTN-RB1VQ", "PLTN-RB1VO-2")) {
            val link = linkOn(model)
            assertTrue("$model: $link", link is FallbackLink)
            assertTrue(link!!.name == "SensorData")
        }
    }

    @Test
    fun `a tablet that isn't on a bike reads nothing`() = assertNull(linkOn("Pixel 8"))
}
