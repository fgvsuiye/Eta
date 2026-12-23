package io.github.mangi.eta.agent.model.catalog

import org.json.JSONArray
import org.json.JSONObject

/**
 * 应用运行时透视工具目录（对齐 Eta Flat 的 app_inspect）。
 * 默认档仅开放 view_tree / extract_list；高级档再开放 inspect_object / find_instances 与 class_query。
 * 引擎为随包原生 libeta_inspect.so，协议与参数保持原生字段口径（display_id / target_ref / max_depth / max_nodes 等）。
 */
internal object AgentRuntimeInspectToolCatalog {
    const val TOOL_NAME = "runtime_inspect"

    fun appendTo(tools: JSONArray, advanced: Boolean = true) {
        val actionEnum = if (advanced) {
            listOf("view_tree", "extract_list", "inspect_object", "find_instances")
        } else {
            listOf("view_tree", "extract_list")
        }
        val actionDesc = if (advanced) {
            "透视动作：view_tree 读取目标应用原生 View 树与列表容器；extract_list 从 RecyclerView/ListView 底层 Adapter 批量提取已加载列表数据与图片/链接 URL；inspect_object 按 target_ref 下钻查看运行时对象字段或集合；find_instances 按类名片段检索活跃内存实例。"
        } else {
            "透视动作：view_tree 读取目标应用原生 View 树与列表容器（绕过反无障碍）；extract_list 从 RecyclerView/ListView 底层 Adapter 批量提取已加载列表数据与图片/链接 URL。"
        }
        val description = if (advanced) {
            "需 Root。零注入只读目标应用 ART 内存与原生 View 树，用于反无障碍页面观察、不翻页批量提取列表及运行时对象深度透视。"
        } else {
            "需 Root。零注入只读目标应用 ART 内存与原生 View 树，用于反无障碍页面观察及不翻页批量提取已加载列表。"
        }
        val properties = JSONObject()
            .put("action", JSONObject().put("type", "string")
                .put("enum", JSONArray(actionEnum)).put("description", actionDesc))
            .put("package_name", text("可选，目标应用精确包名；省略时自动检测当前活跃显示屏的前台应用", 255))
            .put("display_id", integer("可选，Android 显示屏 ID；省略时自动跟随当前活跃画布（主屏或后台虚拟屏）", 0, Int.MAX_VALUE))
            .put("target_ref", text("可选，十六进制对象引用（如 0x12c04800），用于 extract_list 指定列表/Adapter 或 inspect_object 指定对象", 32))
            .put("query", text("action=view_tree 时的可选文本/类名过滤词", 128))
            .put("include_gone", JSONObject().put("type", "boolean").put("default", false)
                .put("description", "action=view_tree 时是否包含 GONE 不可见节点，默认 false"))
            .put("offset", integer("extract_list / inspect_object 集合分页起始索引，默认 0", 0, 10_000).put("default", 0))
            .put("limit", integer("extract_list / inspect_object / find_instances 最多返回条数，默认 20，上限 50", 1, 50).put("default", 20))
            .put("max_depth", integer("extract_list / inspect_object 嵌套对象展开深度，默认 2，上限 4", 1, 4).put("default", 2))
            .put("max_nodes", integer("action=view_tree 时最多返回节点数，默认 120，上限 300", 1, 300).put("default", 120))
        if (advanced) {
            properties.put("class_query", text("action=find_instances 时必填，要检索的类名片段（不区分大小写）", 192))
        }
        tools.put(
            AgentToolSchema.function(
                name = TOOL_NAME,
                description = description,
                parameters = JSONObject().put("type", "object").put("properties", properties)
                    .put("required", JSONArray().put("action")).put("additionalProperties", false),
            ),
        )
    }

    private fun text(description: String, maxLength: Int): JSONObject =
        JSONObject().put("type", "string").put("description", description).put("maxLength", maxLength)

    private fun integer(description: String, minimum: Int, maximum: Int): JSONObject =
        JSONObject().put("type", "integer").put("description", description).put("minimum", minimum).put("maximum", maximum)
}
