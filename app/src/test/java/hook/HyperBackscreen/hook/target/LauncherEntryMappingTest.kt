package hook.HyperBackscreen.hook.target

import hook.HyperBackscreen.hook.target.LauncherEntryMapping.Observation
import hook.HyperBackscreen.hook.target.LauncherEntryMapping.intMarker
import hook.HyperBackscreen.hook.target.LauncherEntryMapping.stringMarker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 按背屏中心 426110614 的 LauncherAppInfo 布局模拟一次探测：
 * String 字段 a b d e g h i l（下标 0..7），int 字段 f k n（0..2），boolean 字段 j o（0..1）。
 * `toString()` 与「条目转跨进程数据」输出的写法照抄宿主。
 */
class LauncherEntryMappingTest {

    private val s = (0 until 8).map(::stringMarker)
    private val name = s[0]; private val mtz = s[2]; private val icon = s[3]
    private val light = s[4]; private val dark = s[5]; private val resId = s[6]; private val bindApp = s[7]

    private fun text(game: Boolean, preset: Boolean) =
        "LauncherAppInfo{mAppName='$name', mMamlPath='$mtz', mIsGame=$game, mAppCardId='$resId', " +
            "mBindApp='$bindApp', mIsDefaultRes=$preset}"

    private fun exported(game: Boolean, preset: Boolean): Map<String, Any?> = mapOf(
        "resId" to resId, "appName" to s[1], "appCardType" to intMarker(1),
        "appIconPath" to icon, "previewLightPath" to light,
        "previewDarkPath" to dark, "bindApp" to bindApp, "isGame" to game, "isPreset" to preset,
    )

    private fun observe(game: Boolean = false, preset: Boolean = false) =
        Observation(text(game, preset), exported(game, preset))

    @Test
    fun resolvesEveryFieldFromHostOutputs() {
        val result = LauncherEntryMapping.resolve(
            stringCount = 8, intCount = 3, base = observe(),
            booleanProbes = listOf(observe(game = true), observe(preset = true)),
        )
        assertNotNull(result)
        result!!
        assertEquals(2, result.mtzPath)
        assertEquals(6, result.resId)
        assertEquals(7, result.bindApp)
        assertEquals(3, result.icon)
        assertEquals(4, result.previewLight)
        assertEquals(5, result.previewDark)
        assertEquals(1, result.cardType)
        assertEquals(0, result.game)
        assertEquals(1, result.preset)
    }

    @Test
    fun missingKeyFailsInsteadOfGuessing() {
        val base = Observation(text(false, false), exported(false, false) - "appIconPath")
        assertNull(
            LauncherEntryMapping.resolve(8, 3, base, listOf(observe(game = true), observe(preset = true)))
        )
    }

    @Test
    fun missingMamlLabelFails() {
        val base = Observation(text(false, false).replace("mMamlPath", "mPath"), exported(false, false))
        assertNull(
            LauncherEntryMapping.resolve(8, 3, base, listOf(observe(game = true), observe(preset = true)))
        )
    }

    @Test
    fun booleanThatFlipsBothKeysIsRejected() {
        val both = Observation(text(true, true), exported(true, true))
        assertNull(LauncherEntryMapping.resolve(8, 3, observe(), listOf(both, observe())))
    }

    @Test
    fun sharedStringFieldIsRejected() {
        val base = Observation(text(false, false), exported(false, false) + ("previewDarkPath" to light))
        assertNull(
            LauncherEntryMapping.resolve(8, 3, base, listOf(observe(game = true), observe(preset = true)))
        )
    }
}
