package com.example.dumb_app.core.taxonomy

/**
 * 动作类型常量（全工程统一）
 */
object ExerciseType {
    const val BICEP_CURL     = 1  // 哑铃弯举
    const val LATERAL_RAISE  = 2  // 侧平举
    const val HAMMER_CURL    = 3  // 哑铃锤式弯举
    const val TRIPLE_CURL            = 4  // 哑铃三头弯举臂屈伸
    const val SQUAT          = 5  // 深蹲
}

/** 动作名（全局统一入口） */
fun exerciseNameOf(type: Int): String = when (type) {
    ExerciseType.BICEP_CURL    -> "哑铃弯举"
    ExerciseType.LATERAL_RAISE -> "侧平举"
    ExerciseType.HAMMER_CURL   -> "哑铃锤式弯举"
    ExerciseType.TRIPLE_CURL           -> "哑铃三头弯举臂屈伸"
    ExerciseType.SQUAT         -> "深蹲"
    else                       -> "动作$type"
}

/**
 * 完成情况标签（按动作类型 + performance 值映射）
 * 说明：performance 为硬件/算法给的离散标签，0=标准，其它见各动作分支
 */
object PerformanceLabels {
    fun name(type: Int, performance: Int?): String {
        if (performance == null) return "--"
        return when (type) {
            ExerciseType.BICEP_CURL -> when (performance) {
                0 -> "标准"
                1 -> "幅度偏小"
                2 -> "借力"
                3 -> "甩动"
                4 -> "下落过快"
                else -> "其他"
            }
            ExerciseType.LATERAL_RAISE -> when (performance) {
                0 -> "标准"
                1 -> "幅度过小"
                2 -> "肩内旋代偿"
                3 -> "躯干代偿"
                4 -> "下落过快"
                else -> "其他"
            }
            ExerciseType.TRIPLE_CURL -> when (performance) {
                0 -> "标准"
                1 -> "幅度偏小"
                2 -> "甩动"
                4 -> "下落过快"
                else -> "其他"
            }
            ExerciseType.HAMMER_CURL -> when (performance) {
                0 -> "标准"
                1 -> "幅度偏小"
                2 -> "甩动"
                4 -> "下落过快"
                else -> "其他"
            }
            else -> "其他"
        }
    }
}
