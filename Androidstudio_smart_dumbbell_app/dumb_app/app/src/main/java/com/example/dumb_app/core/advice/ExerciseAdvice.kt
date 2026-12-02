package com.example.dumb_app.core.advice

import com.example.dumb_app.core.taxonomy.ExerciseType

/** 固定建议的数据结构（UI 可直接用） */
data class AdviceItem(
    val problemWithExplain: String,  // “问题：解释”已合并
    val solution: String             // 解决策略
)

/** 按动作类型返回建议列表（只读常量） */
object ExerciseAdvice {
    fun listFor(type: Int): List<AdviceItem> = when (type) {
        ExerciseType.BICEP_CURL -> listOf(
            AdviceItem(
                problemWithExplain = "借力：身体摆动或利用腰、肩等部位的冲力完成弯举，肱二头肌受力减少，训练效果下降且易受伤。",
                solution = "减轻重量、保持核心稳定、放慢动作、可靠墙弯举防止摆动。"
            ),
            AdviceItem(
                problemWithExplain = "动作幅度过小：上下运动范围不足，未全程收缩或伸展，导致刺激不足、训练效果差。",
                solution = "全程发力（下放至接近伸直、上举至完全收缩）、减轻重量、固定肘关节、用镜子或视频检查。"
            ),
            AdviceItem(
                problemWithExplain = "甩动：用惯性猛抬哑铃，动作不受控。",
                solution = "减轻重量，动作缓慢可控，上举与下放保持稳定节奏。"
            ),
            AdviceItem(
                problemWithExplain = "下落过快：放下时直接借重力，缺乏离心控制。",
                solution = "下放控制 1-2 秒，避免突然下落，保持肌肉张力。"
            )
        )

        ExerciseType.LATERAL_RAISE -> listOf(
            AdviceItem(
                problemWithExplain = "幅度过小：手臂抬举高度不足，三角肌中束刺激不充分。",
                solution = "控制重量，保证手臂抬至与肩同高，避免过低幅度。"
            ),
            AdviceItem(
                problemWithExplain = "肩内旋代偿：手臂向内旋转，肩关节位置不佳，增加肩袖损伤风险。",
                solution = "保持手腕略低于肘关节，动作全程维持中立位或轻微外旋。"
            ),
            AdviceItem(
                problemWithExplain = "躯干代偿：借助身体侧倾或晃动抬起哑铃。",
                solution = "减轻重量、收紧核心、保持躯干稳定，可靠墙或镜子辅助检查。"
            ),
            AdviceItem(
                problemWithExplain = "下落过快：离心阶段缺乏控制，降低肌肉刺激并增加关节冲击。",
                solution = "下放速度放慢至 1-2 秒，全程控制重量。"
            )
        )

        ExerciseType.HAMMER_CURL -> listOf(
            AdviceItem(
                problemWithExplain = "幅度过小：动作行程不足，未完全伸展或收缩。",
                solution = "保证全程动作，下放至接近伸直，上举至完全收缩。"
            ),
            AdviceItem(
                problemWithExplain = "甩动：用惯性猛抬，手臂肌肉受力减少。",
                solution = "减轻重量，保持稳定节奏，动作缓慢可控。"
            ),
            AdviceItem(
                problemWithExplain = "下落过快：回落缺乏离心控制，肌肉刺激不足。",
                solution = "下放速度放慢至 1-2 秒，不依赖重力下落。"
            )
        )

        ExerciseType.TRIPLE_CURL -> listOf(
            AdviceItem(
                problemWithExplain = "借力：身体摆动或利用腰、肩等部位的冲力完成弯举，肱二头肌受力减少，训练效果下降且易受伤。",
                solution = "减轻重量、保持核心稳定、放慢动作、可靠墙弯举防止摆动。"
            ),
            AdviceItem(
                problemWithExplain = "动作幅度过小：上下运动范围不足，未全程收缩或伸展，导致刺激不足、训练效果差。",
                solution = "全程发力（下放至接近伸直、上举至完全收缩）、减轻重量、固定肘关节、用镜子或视频检查。"
            ),
            AdviceItem(
                problemWithExplain = "甩动：用惯性猛抬哑铃，动作不受控。",
                solution = "减轻重量，动作缓慢可控，上举与下放保持稳定节奏。"
            ),
            AdviceItem(
                problemWithExplain = "下落过快：放下时直接借重力，缺乏离心控制。",
                solution = "下放控制 1-2 秒，避免突然下落，保持肌肉张力。"
            )
        )

        else -> emptyList()
    }
}
