package com.zeetech.petrolmap.fuelpricesuk.ads

import com.zeetech.petrolmap.fuelpricesuk.BuildConfig

object AdIds {
    val APP_OPEN: String
        get() = if (BuildConfig.DEBUG) {
            "ca-app-pub-3940256099942544/9257395921"
        } else {
            "ca-app-pub-6425054459696619/3226332390"
        }

    val BANNER: String
        get() = if (BuildConfig.DEBUG) {
            "ca-app-pub-3940256099942544/9214589741"
        } else {
            "ca-app-pub-6425054459696619/6044067422"
        }

    val INTERSTITIAL: String
        get() = if (BuildConfig.DEBUG) {
            "ca-app-pub-3940256099942544/1033173712"
        } else {
            "ca-app-pub-6425054459696619/9791740741"
        }

    val NATIVE: String
        get() = if (BuildConfig.DEBUG) {
            "ca-app-pub-3940256099942544/2247696110"
        } else {
            "ca-app-pub-6425054459696619/9410832911"
        }

    val REWARDED: String
        get() = if (BuildConfig.DEBUG) {
            "ca-app-pub-3940256099942544/5224354917"
        } else {
            "ca-app-pub-6425054459696619/9731710198"
        }
}
