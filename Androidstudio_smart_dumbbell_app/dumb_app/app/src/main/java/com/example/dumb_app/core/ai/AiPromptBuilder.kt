// app/src/main/java/com/example/dumb_app/core/ai/AiPromptBuilder.kt
package com.example.dumb_app.core.ai

import com.example.dumb_app.core.model.Log.LogDayDto
import com.example.dumb_app.core.util.RehabMode

object AiPromptBuilder {

    /**
     * 根据当前模式构造提示词：
     * - 运动模式：保持原有健身分析提示词
     * - 康复模式：更保守、以安全与关节保护为先的康复提示词
     */
    fun buildTrainingAnalysisPrompt(log: LogDayDto): String {
        return if (RehabMode.enabled) buildRehabAnalysisPrompt(log)
        else buildSportAnalysisPrompt(log)
    }

    // ---------------------- 运动模式（原逻辑） ----------------------
    private fun buildSportAnalysisPrompt(log: LogDayDto): String {
        val sb = StringBuilder()
        sb.appendLine("你是一名专业健身教练与运动数据分析师。请对以下一次训练进行专业分析，并给出可执行的改进建议。")
        sb.appendLine("要求：")
        sb.appendLine("1) 先给出整体总结（强项/薄弱项/风险点）")
        sb.appendLine("2) 按动作逐组分析（代表性评分、完成情况标签统计、幅度/节奏/稳定性）")
        sb.appendLine("3) 给出下一次训练的具体建议（重量、次数、技术要点）")
        sb.appendLine("4) 语言简洁、分点列出，字数控制在 100-150 字")
        sb.appendLine()
        sb.appendLine("【思考模式】thinking.type=enabled（请在内部完成分步推理，不要输出思考过程）")
        sb.appendLine()
        sb.appendLine("【原始数据】")
        sb.appendLine("日期：${log.session?.date ?: "--"}  记录ID：${log.session?.recordId ?: "--"}")
        log.items.sortedBy { it.tOrder }.forEachIndexed { idx, item ->
            sb.appendLine("第${idx + 1}组｜type=${item.type} reps=${item.num} weight=${item.tWeight}kg  avgScore=${item.avgScore}")
        }
        return sb.toString()
    }

    // ---------------------- 康复模式（新提示词） ----------------------
    private fun buildRehabAnalysisPrompt(log: LogDayDto): String {
        val sb = StringBuilder()
        sb.appendLine("你是一名运动康复治疗师与运动数据分析师，请基于本次哑铃训练记录，给出以『安全与关节保护』为优先的康复建议。")
        sb.appendLine("要求：")
        sb.appendLine("1) 先列出主要风险与注意事项（肩/肘/腕的潜在应力点、可能诱发不适的动作或负荷），并给出停止标准：疼痛≥5/10、刺痛/麻木、关节不稳、头晕胸闷等。")
        sb.appendLine("2) 给出更保守的剂量建议：依据 weight 与 reps，提出『建议重量、建议次数、建议节奏与休息』；原则是全程可控、无痛或仅轻微不适≤3/10。")
        sb.appendLine("3) 技术与保护要点：姿势对齐、肩胛控制、肘腕中立、握力适中、鼻吸口呼、节奏放慢（建议 2-0-2）。")
        sb.appendLine("4) 家庭化练习建议：简短热身（关节活动度+低负荷弹力带激活）、训练后放松（轻拉伸，必要时冷热敷）、频率（隔天或每日低强度 10-15 分钟）。")
        sb.appendLine("5) 语言简洁、分点列出，字数控制在 100-150 字。")
        sb.appendLine()
        sb.appendLine("【数据限制】本次数据不含幅度与节奏，请不要杜撰；仅基于 reps/weight/avgScore 做保守推断。")
        sb.appendLine("【思考模式】thinking.type=enabled（请在内部完成分步推理，不要输出思考过程）")
        sb.appendLine()
        sb.appendLine("【原始数据】")
        sb.appendLine("日期：${log.session?.date ?: "--"}  记录ID：${log.session?.recordId ?: "--"}")
        log.items.sortedBy { it.tOrder }.forEachIndexed { idx, item ->
            sb.appendLine("第${idx + 1}组｜type=${item.type} reps=${item.num} weight=${item.tWeight}kg  avgScore=${item.avgScore}")
        }
        return sb.toString()
    }
}
