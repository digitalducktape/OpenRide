/*
 * Ported to Kotlin from AfferFree v0.3.3 (https://github.com/doudar/AfferFree: MetricsUpdateSource).
 * Copyright (c) 2026 Anthony Doud, MIT License; the full text is in THIRD_PARTY_NOTICES.md.
 */
package com.onepeloton.workoutservices.library.core.dto.metrics

import android.os.Parcel
import android.os.Parcelable

/**
 * A tag Peloton's workout service sends beside its numbers. OpenRide has no use for it, but before
 * Android 13 a Bundle can't be read at all unless every class in it exists under its own name.
 */
sealed class MetricsUpdateSource : Parcelable {
    override fun describeContents() = 0
    override fun writeToParcel(dest: Parcel, flags: Int) = dest.writeInt(1)

    class Hardware : MetricsUpdateSource() {
        companion object { @JvmField val CREATOR = creator(::Hardware) }
    }

    class App : MetricsUpdateSource() {
        companion object { @JvmField val CREATOR = creator(::App) }
    }

    class Unknown : MetricsUpdateSource() {
        companion object { @JvmField val CREATOR = creator(::Unknown) }
    }
}

private fun creator(new: () -> MetricsUpdateSource) = object : Parcelable.Creator<MetricsUpdateSource> {
    override fun createFromParcel(source: Parcel): MetricsUpdateSource {
        source.readInt()
        return new()
    }

    override fun newArray(size: Int) = arrayOfNulls<MetricsUpdateSource>(size)
}
