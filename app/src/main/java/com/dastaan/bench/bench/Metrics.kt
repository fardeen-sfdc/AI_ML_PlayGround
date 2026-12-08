package com.dastaan.bench.bench

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Debug
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Samples this app's memory (PSS) every half second while a job runs. */
class MemorySampler {
    @Volatile var peakMb: Int = 0
        private set

    fun start(scope: CoroutineScope): Job {
        peakMb = 0
        return scope.launch(Dispatchers.Default) {
            val mi = Debug.MemoryInfo()
            while (isActive) {
                Debug.getMemoryInfo(mi)
                peakMb = maxOf(peakMb, mi.totalPss / 1024)
                delay(500)
            }
        }
    }
}

object DeviceInfo {
    fun json(context: Context): JSONObject {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        return JSONObject()
            .put("manufacturer", Build.MANUFACTURER)
            .put("model", Build.MODEL)
            .put("soc", if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else "n/a")
            .put("android", Build.VERSION.RELEASE)
            .put("total_ram_mb", mi.totalMem / (1024 * 1024))
            .put("available_ram_mb", mi.availMem / (1024 * 1024))
    }
}
