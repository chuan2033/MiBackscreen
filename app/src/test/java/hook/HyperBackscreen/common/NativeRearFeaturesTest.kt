package hook.HyperBackscreen.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NativeRearFeaturesTest {

    @Test
    fun nativeTemplateFromOs4010HasAiMate() {
        // 17 Pro Max OS4.0.10.0 的 /product/media/rearscreen/template/normal/rearScreen.json
        val text = requireNotNull(javaClass.getResource("/rear_template/native_18pro_normal.json")).readText()
        assertTrue(NativeRearFeatures.templateHasAiMate(text))
    }

    @Test
    fun earlierPopsicleTemplateHasNoAiMate() {
        // 更早的 17 Pro Max 原生模板，附加资源模块用它作合并基准。
        val text = File(System.getProperty("user.dir"), "../ksu-module/device_popsicle_template/normal/rearScreen.json")
            .readText()
        assertFalse(NativeRearFeatures.templateHasAiMate(text))
    }

    @Test
    fun aiMateOnlyCountsAsCategoryType() {
        val itemOnly = """{"products":[{"type":"nature","items":[{"resType":"ai-mate"}]}]}"""
        assertFalse(NativeRearFeatures.templateHasAiMate(itemOnly))
        val category = """{"products":[{"type":"nature"},{"type":"ai-mate","items":[]}]}"""
        assertTrue(NativeRearFeatures.templateHasAiMate(category))
    }

    @Test
    fun malformedTemplatesKeepUnlock() {
        assertFalse(NativeRearFeatures.templateHasAiMate(""))
        assertFalse(NativeRearFeatures.templateHasAiMate("not json"))
        assertFalse(NativeRearFeatures.templateHasAiMate("""[{"type":"ai-mate"}]"""))
        assertFalse(NativeRearFeatures.templateHasAiMate("""{"products":{"type":"ai-mate"}}"""))
        assertFalse(NativeRearFeatures.templateHasAiMate("""{"products":[{"type":["ai-mate"]}]}"""))
    }
}
