package com.oiltracker.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class MachineRow(
    val id: String,
    var oil10: String = "",     // "*" تعني الماكينة ما فيهاش هاد الزيت
    var oil68: String = "",
    var bati: String = "",
    var status: String = ""     // PDP, STOP, Graissage...
)

object OilRepository {
    private const val PREFS_NAME = "oil_tracker_prefs"
    private const val KEY_MACHINES = "machines_json"
    private var isLoaded = false

    val machines = mutableListOf(
        MachineRow("385", oil10 = "", oil68 = "", bati = "*"),
        MachineRow("380", oil10 = "", oil68 = "", bati = "*"),
        MachineRow("360", oil10 = "", oil68 = "", bati = "*"),
        MachineRow("Z75", oil10 = "", oil68 = "*", bati = "*"),
        MachineRow("361", oil10 = "", oil68 = "", bati = "")
    )

    var lastHeardText: String = ""
    var lastResultText: String = ""
    var onDataChanged: (() -> Unit)? = null

    fun load(context: Context) {
        if (isLoaded) return
        isLoaded = true
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_MACHINES, null) ?: return
        try {
            val arr = JSONArray(raw)
            if (arr.length() > 0) {
                machines.clear()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    machines.add(
                        MachineRow(
                            id = obj.optString("id"),
                            oil10 = obj.optString("oil10"),
                            oil68 = obj.optString("oil68"),
                            bati = obj.optString("bati"),
                            status = obj.optString("status")
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
    }

    fun save(context: Context) {
        val arr = JSONArray()
        for (m in machines) {
            val obj = JSONObject().apply {
                put("id", m.id)
                put("oil10", m.oil10)
                put("oil68", m.oil68)
                put("bati", m.bati)
                put("status", m.status)
            }
            arr.put(obj)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MACHINES, arr.toString())
            .apply()
    }

    fun clearDailyValues(context: Context) {
        for (m in machines) {
            if (m.oil10 != "*") m.oil10 = ""
            if (m.oil68 != "*") m.oil68 = ""
            if (m.bati != "*") m.bati = ""
            m.status = ""
        }
        save(context)
        onDataChanged?.invoke()
    }

    fun parseAndSave(context: Context, rawText: String): String {
        load(context)
        lastHeardText = rawText
        val text = normalizeText(rawText)

        // 1. البحث عن الماكينة المسجلة
        val machine = machines.firstOrNull { m ->
            Regex("\\b${Regex.escape(m.id.lowercase())}\\b").containsMatchIn(text)
        }
        if (machine == null) {
            val msg = "الماكينة غير معروفة"
            lastResultText = "$msg: $rawText"
            onDataChanged?.invoke()
            return msg
        }

        // 2. الحالات الخاصة (PDP / STOP / زيرو زيرو)
        if (text.contains("pdp")) {
            machine.status = "PDP"
            save(context)
            lastResultText = "${machine.id} -> PDP"
            onDataChanged?.invoke()
            return "${machine.id}، بي دي بي"
        }
        if (text.contains("stop")) {
            machine.status = "STOP"
            save(context)
            lastResultText = "${machine.id} -> STOP"
            onDataChanged?.invoke()
            return "${machine.id}، سطوب"
        }
        if (text.contains("0 0") || text.contains("00")) {
            if (machine.oil10 != "*") machine.oil10 = "0"
            if (machine.oil68 != "*") machine.oil68 = "0"
            machine.status = "OK"
            save(context)
            lastResultText = "${machine.id} -> 0 / 0"
            onDataChanged?.invoke()
            return "${machine.id}، زيرو زيرو"
        }

        val feedback = mutableListOf(machine.id)

        // 3. استخراج زيت 10
        Regex("(?:زيت\\s*)?10\\s+([0-9]+(?:\\.[0-9]+)?)").find(text)?.let {
            val v = it.groupValues[1]
            if (machine.oil10 != "*") {
                machine.oil10 = v
                feedback.add("عشرة $v")
            }
        }

        // 4. استخراج زيت 68
        Regex("(?:زيت\\s*)?68\\s+([0-9]+(?:\\.[0-9]+)?)").find(text)?.let {
            val v = it.groupValues[1]
            if (machine.oil68 != "*") {
                machine.oil68 = v
                feedback.add("ثمانية وستين $v")
            }
        }

        // 5. استخراج الباتي
        Regex("(?:الباتي|باتي)\\s+([0-9]+(?:\\.[0-9]+)?)").find(text)?.let {
            val v = it.groupValues[1]
            if (machine.bati != "*") {
                machine.bati = v
                feedback.add("باتي $v")
            }
        }

        // 6. الكريساج
        if (text.contains("كريساج")) {
            val gVal = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*(?:في\\s*)?كريساج|كريساج\\s*([0-9]+(?:\\.[0-9]+)?)").find(text)
            val v = gVal?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() } ?: "0"
            machine.status = "Graissage: $v"
            feedback.add("كريساج $v")
        }

        save(context)
        val reply = if (feedback.size > 1) feedback.joinToString("، ") else "لم أفهم القيم لـ ${machine.id}"
        lastResultText = reply
        onDataChanged?.invoke()
        return reply
    }

    private fun normalizeText(input: String): String {
        var s = input.lowercase()
            .replace("٠", "0").replace("١", "1").replace("٢", "2").replace("٣", "3").replace("٤", "4")
            .replace("٥", "5").replace("٦", "6").replace("٧", "7").replace("٨", "8").replace("٩", "9")
            .replace("بي دي بي", "pdp").replace("ب د ب", "pdp")
            .replace("سطوب", "stop").replace("ستوب", "stop")
            .replace("زيد ", "z").replace("زاد ", "z")
            .replace("زيت العشرة", "10").replace("العشرة", "10").replace("عشرة", "10")
            .replace("زيرو", "0").replace("صفر", "0")
            .replace("جوج", "2").replace("اثنان", "2").replace("واحد", "1").replace("نص", "0.5")
            .replace("فاصلة", ".").replace(",", ".")
            .replace("إترو", "").replace("اترو", "").replace("لتر", "").replace("في ", " ")
            .replace(Regex("\\s+"), " ").trim()
        // تصحيح الأرقام المفصولة مثل "0 15" إلى "0.15"
        s = s.replace(Regex("\\b0\\s+([1-9][0-9]*)\\b"), "0.$1")
        return s
    }
}
