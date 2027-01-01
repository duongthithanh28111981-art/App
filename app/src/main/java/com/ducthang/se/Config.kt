package com.ducthang.se

import android.content.Context

object Config {
    var aimNeck = false
    var dotLocked = false

    var dotX = 0
    var dotY = 0

    // MỚI: độ mạnh AimNeck (55..99)
    var accuracy = 75
    // Giữ lại để tương thích — không còn dùng trực tiếp trong step()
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
            putInt("accuracy", accuracy)
            putFloat("sens", sensitivity)
        }.apply()
    }

    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences("dthang", Context.MODE_PRIVATE)
        aimNeck = p.getBoolean("aimNeck", false)
        accuracy = p.getInt("accuracy", 75).coerceIn(55, 99)
        sensitivity = p.getFloat("sens", 2.4f)
    }
}
