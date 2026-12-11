package hook.HyperBackscreen.hook.target

/**
 * 智能助理（com.miui.personalassistant）里的混淆类。
 *
 * 判据在智能助理 25.41.91（17 Pro Max OS4.0.10.0）与 18 Pro Max ROM 版上核对过，各只命中一个类；
 * 类里的方法再按签名定位（见 PersonalAssistantHooks）。
 */
internal object AssistantTargets {
    /** 公共请求参数：(Context, String)JSONObject 生成环境信号，里面带 assistantVersion / launchVersion。 */
    @JvmField
    val COMMON_PARAMS = ClassTarget(
        id = "assistant_common_params",
        packages = emptyList(),
        strings = listOf("assistantVersion", "launchVersion"),
        exactStrings = true,
    )

    /** 背屏小部件商店的预置目录解析：()ArrayList 读系统预置，(PresetCategory, String) 转换分类。 */
    @JvmField
    val PRESET_PARSER = ClassTarget(
        id = "assistant_preset_parser",
        packages = emptyList(),
        strings = listOf("parsePresetJson: file is empty"),
        exactStrings = true,
    )
}
