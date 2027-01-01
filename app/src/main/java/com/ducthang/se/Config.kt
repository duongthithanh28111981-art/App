package com.ducthang.se

import android.content.Context

object Config {
    var aimNeck = false
    var dotLocked = false

    var dotX = 0
    var dotY = 0

    var sensitivity = 2.4f
    var scanRadius = 220
    var loopMs = 12L
    var stickyRadiusPx = 80
    var neckBandLow = 0.20f
    var neckBandHigh = 0.55f

    var crossX = 0
    var crossY = 0
    var screenW = 0
    var screenH = 0
    var downScale = 4

    fun save(ctx: Context) {
        ctx.getSharedPreferences("dthang", Context.MODE_PRIVATE).edit().apply {
            putBoolean("aimNeck", aimNeck)
            putFloat("sens", sensitivity)
        }.apply()
    }

    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences("dthang", Context.MODE_PRIVATE)
        aimNeck = p.getBoolean("aimNeck", false)
        sensitivity = p.getFloat("sens", 2.4f)
    }
}
