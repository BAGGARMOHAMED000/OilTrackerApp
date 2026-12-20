package com.oiltracker.app

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var tableLayout: TableLayout
    private lateinit var btnTour: Button
    private lateinit var lblLastVoice: TextView
    private var testRecognizer: SpeechRecognizer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OilRepository.load(this)
        requestPermissionsIfNeeded()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }

        // زر بدء / إيقاف وضع الجولة
        btnTour = Button(this).apply {
            setOnClickListener { toggleTour() }
        }
        updateTourButton()
        root.addView(btnTour)

        // زر تجربة الصوت مباشرة من الشاشة
        val btnTestVoice = Button(this).apply {
            text = "تجربة التسجيل الصوتي الآن"
            setOnClickListener { testVoiceNow() }
        }
        root.addView(btnTestVoice)

        // مؤشر آخر قراءة صوتية
        lblLastVoice = TextView(this).apply {
            text = "آخر قراءة: --"
            setPadding(0, 8, 0, 8)
            textSize = 14f
        }
        root.addView(lblLastVoice)

        // مؤشر حساسية النقر
        val lblSens = TextView(this).apply {
            text = "حساسية النقر: ${TourService.tapThreshold.toInt()} (كلما قل الرقم زادت الحساسية)"
        }
        val seekSens = SeekBar(this).apply {
            max = 25
            progress = (TourService.tapThreshold - 8).toInt().coerceIn(0, 25)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    TourService.tapThreshold = (p + 8).toFloat()
                    lblSens.text = "حساسية النقر: ${TourService.tapThreshold.toInt()} (كلما قل الرقم زادت الحساسية)"
                }
                override fun onStartTrackingTouch(p0: SeekBar?) {}
                override fun onStopTrackingTouch(p0: SeekBar?) {}
            })
        }
        root.addView(lblSens)
        root.addView(seekSens)

        // أزرار التحكم (إضافة ماكينة + يوم جديد + تصدير Excel)
        val rowBtns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnAdd = Button(this).apply {
            text = "+ ماكينة"
            setOnClickListener { showAddMachineDialog() }
        }
        val btnReset = Button(this).apply {
            text = "يوم جديد"
            setOnClickListener { confirmReset() }
        }
        val btnExport = Button(this).apply {
            text = "تصدير Excel"
            setOnClickListener { exportToCsv() }
        }
        rowBtns.addView(btnAdd, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        rowBtns.addView(btnReset, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        rowBtns.addView(btnExport, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(rowBtns)

        // الطابلو
        tableLayout = TableLayout(this).apply { isStretchAllColumns = true }
        val scroll = ScrollView(this).apply { addView(tableLayout) }
        root.addView(scroll)

        setContentView(root)
        refreshTable()
        OilRepository.onDataChanged = { runOnUiThread { refreshTable() } }
    }

    private fun updateTourButton() {
        if (TourService.isRunning) {
            btnTour.text = "إيقاف وضع الجولة (شغال الآن)"
            btnTour.setBackgroundColor(Color.parseColor("#C62828"))
            btnTour.setTextColor(Color.WHITE)
        } else {
            btnTour.text = "بدء الجولة (النقر مرتين في الجيب)"
            btnTour.setBackgroundColor(Color.parseColor("#2E7D32"))
            btnTour.setTextColor(Color.WHITE)
        }
    }

    private fun toggleTour() {
        val intent = Intent(this, TourService::class.java)
        if (TourService.isRunning) {
            stopService(intent)
            TourService.isRunning = false
            updateTourButton()
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissionsIfNeeded()
                Toast.makeText(this, "المرجو السماح بصلاحية الميكروفون أولاً ثم أعد الضغط", Toast.LENGTH_LONG).show()
                return
            }
            ContextCompat.startForegroundService(this, intent)
            TourService.isRunning = true
            updateTourButton()
        }
    }

    private fun testVoiceNow() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissionsIfNeeded()
            return
        }
        lblLastVoice.text = "جاري الاستماع... تكلّم الآن"
        testRecognizer?.destroy()
        testRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        testRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
                val reply = OilRepository.parseAndSave(applicationContext, spoken)
                Toast.makeText(this@MainActivity, reply, Toast.LENGTH_SHORT).show()
            }
            override fun onError(error: Int) {
                lblLastVoice.text = "تعذر التقاط الصوت (كود الخطأ: $error)"
            }
            override fun onReadyForSpeech(p0: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(p0: Float) {}
            override fun onBufferReceived(p0: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(p0: Bundle?) {}
            override fun onEvent(p0: Int, p1: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-MA")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        testRecognizer?.startListening(intent)
    }

    private fun refreshTable() {
        if (OilRepository.lastHeardText.isNotEmpty()) {
            lblLastVoice.text = "سمعت: ${OilRepository.lastHeardText}\nالنتيجة: ${OilRepository.lastResultText}"
        }
        tableLayout.removeAllViews()
        addTableRow(listOf("الماكينة", "زيت 10", "زيت 68", "الباتي", "الحالة"), isHeader = true, machineIndex = -1)
        OilRepository.machines.forEachIndexed { index, m ->
            addTableRow(listOf(m.id, m.oil10, m.oil68, m.bati, m.status), isHeader = false, machineIndex = index)
        }
    }

    private fun addTableRow(cells: List<String>, isHeader: Boolean, machineIndex: Int) {
        val bgColor = when {
            isHeader -> Color.parseColor("#1E3A5F")
            machineIndex % 2 == 0 -> Color.WHITE
            else -> Color.parseColor("#F1F5F9")
        }
        val row = TableRow(this).apply {
            setBackgroundColor(bgColor)
            setPadding(4, 14, 4, 14)
            if (!isHeader && machineIndex >= 0) {
                setOnClickListener { showEditMachineDialog(machineIndex) }
            }
        }
        for (c in cells) {
            val tv = TextView(this).apply {
                text = c.ifEmpty { "-" }
                gravity = Gravity.CENTER
                setTextColor(if (isHeader) Color.WHITE else Color.BLACK)
                textSize = 15f
            }
            row.addView(tv)
        }
        tableLayout.addView(row)
    }

    private fun showAddMachineDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 10)
        }
        val input = EditText(this).apply { hint = "رقم الماكينة (مثلاً: 390 أو Z80)" }
        val cb10 = CheckBox(this).apply { text = "تستعمل زيت 10"; isChecked = true }
        val cb68 = CheckBox(this).apply { text = "تستعمل زيت 68"; isChecked = true }
        val cbBati = CheckBox(this).apply { text = "تستعمل الباتي"; isChecked = false }

        layout.addView(input)
        layout.addView(cb10)
        layout.addView(cb68)
        layout.addView(cbBati)

        AlertDialog.Builder(this)
            .setTitle("إضافة ماكينة جديدة")
            .setView(layout)
            .setPositiveButton("إضافة") { _, _ ->
                val id = input.text.toString().trim().uppercase()
                if (id.isNotEmpty()) {
                    OilRepository.machines.add(
                        MachineRow(
                            id = id,
                            oil10 = if (cb10.isChecked) "" else "*",
                            oil68 = if (cb68.isChecked) "" else "*",
                            bati = if (cbBati.isChecked) "" else "*"
                        )
                    )
                    OilRepository.save(this)
                    refreshTable()
                }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun showEditMachineDialog(index: Int) {
        val m = OilRepository.machines[index]
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 10)
        }
        val in10 = EditText(this).apply { hint = "زيت 10 (أو * إذا غير موجود)"; setText(m.oil10) }
        val in68 = EditText(this).apply { hint = "زيت 68 (أو * إذا غير موجود)"; setText(m.oil68) }
        val inBati = EditText(this).apply { hint = "الباتي (أو * إذا غير موجود)"; setText(m.bati) }
        val inStatus = EditText(this).apply { hint = "الحالة (PDP / STOP / OK)"; setText(m.status) }

        layout.addView(in10)
        layout.addView(in68)
        layout.addView(inBati)
        layout.addView(inStatus)

        AlertDialog.Builder(this)
            .setTitle("تعديل الماكينة ${m.id}")
            .setView(layout)
            .setPositiveButton("حفظ") { _, _ ->
                m.oil10 = in10.text.toString().trim()
                m.oil68 = in68.text.toString().trim()
                m.bati = inBati.text.toString().trim()
                m.status = inStatus.text.toString().trim()
                OilRepository.save(this)
                refreshTable()
            }
            .setNeutralButton("حذف الماكينة") { _, _ ->
                OilRepository.machines.removeAt(index)
                OilRepository.save(this)
                refreshTable()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun confirmReset() {
        AlertDialog.Builder(this)
            .setTitle("تفريغ قراءات اليوم")
            .setMessage("هل تريد مسح الأرقام المسجلة لبدء يوم جديد؟ (ستبقى لائحة الماكينات والنجوم * محفوظة)")
            .setPositiveButton("نعم") { _, _ ->
                OilRepository.clearDailyValues(this)
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun exportToCsv() {
        val dateStr = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date())
        val fileName = "Oil_Report_$dateStr.csv"
        val sb = StringBuilder("\uFEFFMachine,Oil 10,Oil 68,Bati,Status\n")
        for (m in OilRepository.machines) {
            sb.append("${m.id},${m.oil10},${m.oil68},${m.bati},${m.status}\n")
        }
        val bytes = sb.toString().toByteArray(Charsets.UTF_8)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    Toast.makeText(this, "تم حفظ الملف في مجلد التنزيلات (Downloads):\n$fileName", Toast.LENGTH_LONG).show()
                    return
                }
            }
            val dir = getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
            val file = File(dir, fileName)
            file.writeBytes(bytes)
            Toast.makeText(this, "تم الحفظ في:\n${file.absolutePath}", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "خطأ في التصدير: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun requestPermissionsIfNeeded() {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) ActivityCompat.requestPermissions(this, missing.toTypedArray(), 100)
    }

    override fun onDestroy() {
        testRecognizer?.destroy()
        super.onDestroy()
    }
}
