package com.babymonitor.app

import android.content.Context
import java.security.SecureRandom

/** Small wrapper around SharedPreferences. */
object Prefs {
    private fun sp(c: Context) =
        c.applicationContext.getSharedPreferences("babymon", Context.MODE_PRIVATE)

    // --- Baby phone ---

    /** The 6-digit PIN the baby phone expects. Generated once, then persisted. */
    fun babyPin(c: Context): String =
        sp(c).getString("baby_pin", null) ?: newBabyPin(c)

    fun newBabyPin(c: Context): String {
        val pin = "%06d".format(SecureRandom().nextInt(1_000_000))
        sp(c).edit().putString("baby_pin", pin).apply()
        return pin
    }

    fun useFront(c: Context): Boolean = sp(c).getBoolean("use_front", false)
    fun setUseFront(c: Context, v: Boolean) {
        sp(c).edit().putBoolean("use_front", v).apply()
    }

    // --- Parent phone ---

    fun parentPin(c: Context): String = sp(c).getString("parent_pin", "") ?: ""
    fun setParentPin(c: Context, v: String) {
        sp(c).edit().putString("parent_pin", v).apply()
    }

    fun lastDevice(c: Context): String? = sp(c).getString("last_device", null)
    fun setLastDevice(c: Context, v: String) {
        sp(c).edit().putString("last_device", v).apply()
    }

    fun lastManualHost(c: Context): String = sp(c).getString("last_manual_host", "") ?: ""
    fun setLastManualHost(c: Context, v: String) {
        sp(c).edit().putString("last_manual_host", v).apply()
    }
}
