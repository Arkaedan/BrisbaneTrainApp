package com.arkaedan.nexttrain

import android.app.Application
import com.arkaedan.nexttrain.data.Favourites
import com.arkaedan.nexttrain.data.FeedRepository
import com.arkaedan.nexttrain.data.LocationProvider
import com.arkaedan.nexttrain.data.RailData
import com.arkaedan.nexttrain.data.TripHeadsigns

class NextTrainApp : Application() {
    val railData: RailData by lazy {
        RailData.parse(assets.open("rail_data.json").bufferedReader().use { it.readText() })
    }
    val favourites by lazy { Favourites(this) }
    val feedRepository by lazy { FeedRepository() }
    val locationProvider by lazy { LocationProvider(this) }
    val tripHeadsigns by lazy { TripHeadsigns(this, railData.routes.keys) }
}
