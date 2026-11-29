package com.themoon.y1

/** The device model, for the code that is only for one device. */
object DeviceModel {
    /** True on the Y2 ([model] is `Build.MODEL`). */
    fun isY2(model: String?): Boolean = model?.trim() == "Y2"

    /** True on the Y1 ([model] is `Build.MODEL`). */
    fun isY1(model: String?): Boolean = model?.trim() == "Y1"

    /** "Y1" on the Y1, else "Y2" (the same choice as `WheelPads.useFor`). [model] is `Build.MODEL`. */
    fun name(model: String?): String = if (isY1(model)) "Y1" else "Y2"

    /** "Innioasis Y1" or "Innioasis Y2": the name that other devices show (Bluetooth, Jellyfin). */
    fun productName(model: String?): String = "Innioasis " + name(model)
}
