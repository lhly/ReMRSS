package top.zainzh.rearscreen.platform.mods

import org.json.JSONArray
import org.json.JSONObject

/** The signed declaration contains content, not a layout. Scene roots are built by the host. */
class ModPanelContract internal constructor(
    val summary: String,
    internal val useScene: JSONObject?,
    internal val settingsScene: JSONObject?,
    internal val tool: String?,
    internal val firstActionPath: String?,
) {
    companion object {
        internal const val PAYLOAD_PATH = "panel.v1.json"
        internal const val MAX_BYTES = 24 * 1024
        private val settingsTypes = setOf("settings.input", "settings.number", "settings.toggle", "settings.select", "settings.action")

        internal fun parse(document: JSONObject, validateScene: (JSONObject) -> Unit): ModPanelContract {
            require(document.keys().asSequence().all { it in setOf("version", "summary", "status", "actions", "settings", "tool") }) {
                "panel.v1.json 包含未知字段"
            }
            val version = document.opt("version")
            require(version is Number && version.toDouble() == 1.0) { "panel.version 必须为 1" }
            val summary = text(document, "summary", 160)
            val tool = if (document.has("tool")) text(document, "tool", 80) else null
            val status = nodes(document, "status", 6)
            val actions = nodes(document, "actions", 3)
            val settings = nodes(document, "settings", 12)
            status.forEach { node ->
                require(node.optString("type") == "settings.row" && node.has("value") &&
                    node.keys().asSequence().all { it in setOf("type", "label", "value", "hint") }) {
                    "status 只允许有值的只读行"
                }
            }
            actions.forEach { node ->
                require(node.optString("type") in setOf("ui.button", "ui.confirm") &&
                    !node.has("visibleWhen") && !node.has("enabled")) {
                    "actions 只允许直接操作或确认操作，不能声明布局、显隐或禁用"
                }
            }
            settings.forEach { node ->
                require(node.optString("type") in settingsTypes && !node.has("visibleWhen")) {
                    "settings 只允许输入控件，保存和取消由宿主生成"
                }
            }
            require(settings.map { it.getJSONObject("value").getString("bind") }.distinct().size == settings.size) {
                "settings 不能重复绑定同一字段"
            }
            val use = (status + actions).takeIf { it.isNotEmpty() }?.let { scene(it).also(validateScene) }
            val config = settings.takeIf { it.isNotEmpty() }?.let {
                scene(it + listOf(JSONObject().put("type", "settings.save"), JSONObject().put("type", "settings.discard")))
                    .also(validateScene)
            }
            return ModPanelContract(summary, use, config, tool, actions.indexOfFirst { it.getString("type") == "ui.button" }
                .takeIf { it >= 0 }?.let { "root.${status.size + it}" })
        }

        private fun text(obj: JSONObject, key: String, max: Int): String {
            val value = obj.opt(key)
            require(value is String && value.isNotBlank() && value == value.trim() &&
                value.length <= max && value.none(Char::isISOControl)) { "panel.$key 无效" }
            return value
        }

        private fun nodes(obj: JSONObject, key: String, max: Int): List<JSONObject> {
            if (!obj.has(key)) return emptyList()
            val items = obj.getJSONArray(key)
            require(items.length() <= max) { "panel.$key 最多 $max 项" }
            val nodes = List(items.length()) { items.getJSONObject(it) }
            require(nodes.map { text(it, "label", 80) }.distinct().size == nodes.size) { "panel.$key 标签不能重复" }
            return nodes
        }

        private fun scene(nodes: List<JSONObject>): JSONObject = JSONObject().put("scene", "settings")
            .put("root", JSONObject().put("type", "layout.column").put("gap", 8).put("children", JSONArray(nodes)))
    }
}
