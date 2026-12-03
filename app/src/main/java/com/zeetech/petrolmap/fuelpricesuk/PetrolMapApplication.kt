package com.zeetech.petrolmap.fuelpricesuk

import android.app.Application
import com.zeetech.petrolmap.fuelpricesuk.ads.AdConfigManager
import com.zeetech.petrolmap.fuelpricesuk.ads.AppOpenAdManager
import com.zeetech.petrolmap.fuelpricesuk.billing.BillingManager
import com.zeetech.petrolmap.fuelpricesuk.billing.PaywallScheduler

class PetrolMapApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AdConfigManager.initialize(this)
        BillingManager.initialize(this)
        PaywallScheduler.initialize(this)
        AppOpenAdManager.initialize(this)
    }
}
