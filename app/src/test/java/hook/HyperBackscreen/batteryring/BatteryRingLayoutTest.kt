package hook.HyperBackscreen.batteryring

import hook.HyperBackscreen.common.Constants
import org.junit.Assert.assertEquals
import org.junit.Test

class BatteryRingLayoutTest {
    private fun layout(vararg pairs: Pair<String, String>): BatteryRingLayout {
        val values = pairs.toMap()
        return BatteryRingLayout.of(BatteryPercentPosition.RIGHT) { values[it] }
    }

    @Test
    fun missingWeightKeepsLegacyBold() {
        // 旧版本没有这个键：读到的空值要落在 700，升级后背屏数字观感不变。
        assertEquals(700, layout().percentTextWeight)
        assertEquals(700, BatteryRingLayout.defaultFor(BatteryPercentPosition.RIGHT).percentTextWeight)
    }

    @Test
    fun weightIsQuantizedToHundreds() {
        assertEquals(500, layout(Constants.KEY_BATTERY_PERCENT_TEXT_WEIGHT to "537").percentTextWeight)
        assertEquals(600, layout(Constants.KEY_BATTERY_PERCENT_TEXT_WEIGHT to "561").percentTextWeight)
        assertEquals(300, layout(Constants.KEY_BATTERY_PERCENT_TEXT_WEIGHT to "349").percentTextWeight)
    }

    @Test
    fun weightIsClampedToSupportedRange() {
        assertEquals(300, layout(Constants.KEY_BATTERY_PERCENT_TEXT_WEIGHT to "100").percentTextWeight)
        assertEquals(900, layout(Constants.KEY_BATTERY_PERCENT_TEXT_WEIGHT to "1200").percentTextWeight)
        assertEquals(700, layout(Constants.KEY_BATTERY_PERCENT_TEXT_WEIGHT to "not-a-number").percentTextWeight)
    }

    @Test
    fun weightIsPersistedWithTheOtherLayoutEntries() {
        val layout = BatteryRingLayout.defaultFor(BatteryPercentPosition.RIGHT)
            .copy(percentTextWeight = 400)
        val entries = layout.entries(BatteryPercentPosition.RIGHT).toMap()
        assertEquals("400", entries[Constants.KEY_BATTERY_PERCENT_TEXT_WEIGHT])
        // 落盘的每一项都能按 of() 原样读回来。
        assertEquals(400, BatteryRingLayout.of(BatteryPercentPosition.RIGHT) { entries[it] }.percentTextWeight)
    }

    @Test
    fun chargeSweepDefaultsOnAndOnlyExplicitZeroTurnsItOff() {
        // 旧版本没有这个键：保持有流光
        assertEquals(true, layout().chargeSweepEnabled)
        assertEquals(true, layout(Constants.KEY_BATTERY_CHARGE_SWEEP to "1").chargeSweepEnabled)
        assertEquals(false, layout(Constants.KEY_BATTERY_CHARGE_SWEEP to "0").chargeSweepEnabled)
        val off = BatteryRingLayout.defaultFor(BatteryPercentPosition.RIGHT).copy(chargeSweepEnabled = false)
        val entries = off.entries(BatteryPercentPosition.RIGHT).toMap()
        assertEquals("0", entries[Constants.KEY_BATTERY_CHARGE_SWEEP])
        assertEquals(false, BatteryRingLayout.of(BatteryPercentPosition.RIGHT) { entries[it] }.chargeSweepEnabled)
    }

    @Test
    fun percentShadowDefaultsOnAndOnlyExplicitZeroTurnsItOff() {
        // 旧版本数字固定带投影、没有这个键：读到空值保持有阴影，升级后观感不变。
        assertEquals(true, layout().percentShadowEnabled)
        assertEquals(true, BatteryRingLayout.defaultFor(BatteryPercentPosition.LEFT).percentShadowEnabled)
        assertEquals(true, layout(Constants.KEY_BATTERY_PERCENT_SHADOW to "garbage").percentShadowEnabled)
        assertEquals(false, layout(Constants.KEY_BATTERY_PERCENT_SHADOW to " 0 ").percentShadowEnabled)
        val off = BatteryRingLayout.defaultFor(BatteryPercentPosition.RIGHT).copy(percentShadowEnabled = false)
        val entries = off.entries(BatteryPercentPosition.RIGHT).toMap()
        assertEquals("0", entries[Constants.KEY_BATTERY_PERCENT_SHADOW])
        assertEquals(false, BatteryRingLayout.of(BatteryPercentPosition.RIGHT) { entries[it] }.percentShadowEnabled)
    }

    @Test
    fun musicColorDefaultsOnAndOnlyExplicitZeroTurnsItOff() {
        assertEquals(true, layout().musicColorEnabled)
        assertEquals(true, BatteryRingLayout.defaultFor(BatteryPercentPosition.LEFT).musicColorEnabled)
        assertEquals(true, layout(Constants.KEY_BATTERY_MUSIC_COLOR to "garbage").musicColorEnabled)
        assertEquals(false, layout(Constants.KEY_BATTERY_MUSIC_COLOR to "0").musicColorEnabled)
        val off = BatteryRingLayout.defaultFor(BatteryPercentPosition.RIGHT).copy(musicColorEnabled = false)
        val entries = off.entries(BatteryPercentPosition.RIGHT).toMap()
        assertEquals("0", entries[Constants.KEY_BATTERY_MUSIC_COLOR])
        assertEquals(false, BatteryRingLayout.of(BatteryPercentPosition.RIGHT) { entries[it] }.musicColorEnabled)
    }
}
