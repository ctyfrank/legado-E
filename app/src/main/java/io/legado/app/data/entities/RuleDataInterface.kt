package io.legado.app.data.entities

/**
 * 纯本地版：原来位于 model/analyzeRule 下，
 * 去掉了书源规则后仅为 Book / BookChapter 保存自定义变量。
 */
interface RuleDataInterface {

    val variableMap: HashMap<String, String>

    fun putVariable(key: String, value: String?): Boolean {
        val keyExist = variableMap.contains(key)
        return when {
            value == null -> {
                variableMap.remove(key)
                keyExist
            }

            value.length < 10000 -> {
                variableMap[key] = value
                true
            }

            else -> {
                // 超长变量（原 RuleBigDataHelp 保存）已随书源规则移除
                variableMap.remove(key)
                keyExist
            }
        }
    }

    fun getVariable(key: String): String {
        return variableMap[key] ?: ""
    }

}