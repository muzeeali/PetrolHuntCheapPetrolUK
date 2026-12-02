package com.zeetech.petrolmap.fuelpricesuk

import android.app.Application
import com.zeetech.petrolmap.fuelpricesuk.ads.AdConfigManager
import com.zeetech.petrolmap.fuelpricesuk.ads.AppOpenAdManager

class PetrolMapApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AdConfigManager.initialize(this)
        AppOpenAdManager.initialize(this)
    }
}
