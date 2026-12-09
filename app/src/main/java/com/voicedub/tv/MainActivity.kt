package com.voicedub.tv

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    private lateinit var previewView: PreviewView
    private lateinit var statusText: TextView
    private lateinit var sourceText: TextView
    private lateinit var translatedText: TextView
    private lateinit var startButton: Button
    private lateinit var speedSeek: SeekBar
    private lateinit var volumeSeek: SeekBar

    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val languageIdentifier by lazy { LanguageIdentification.getClient() }
    private val deduplicator = SubtitleDeduplicator()
    private val processing = AtomicBoolean(false)

    private var analysisUseCase: ImageAnalysis? = null
    private var running = false
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var activeTranslator: Translator? = null
    private var activeSourceLanguage: String? = null
    private var speechRate = 1.0f
    private var speechVolume = 0.9f

    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCamera() else showStatus("Для сканирования нужен доступ к камере")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(7, 11, 18)
        window.navigationBarColor = Color.rgb(7, 11, 18)
        buildInterface()
        tts = TextToSpeech(this, this)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(7, 11, 18))
            setPadding(dp(16), dp(12), dp(16), dp(14))
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        header.addView(label("VOICEDUB TV", 22f, Color.WHITE, true))
        header.addView(label("Перевод субтитров через камеру", 13f, Color.rgb(145, 164, 185)))
        root.addView(header, LinearLayout.LayoutParams(-1, dp(58)))

        val cameraFrame = FrameLayout(this).apply {
            background = rounded(Color.rgb(13, 22, 34), 22)
            clipToOutline = true
        }
        previewView = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        cameraFrame.addView(previewView, FrameLayout.LayoutParams(-1, -1))

        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(Color.argb(225, 7, 11, 18), 16)
        }
        sourceText = label("Наведите камеру на субтитры", 14f, Color.rgb(190, 204, 220))
        translatedText = label("Русский перевод появится здесь", 18f, Color.WHITE, true)
        overlay.addView(sourceText)
        overlay.addView(translatedText)
        val overlayParams = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            setMargins(dp(12), 0, dp(12), dp(12))
        }
        cameraFrame.addView(overlay, overlayParams)
        root.addView(cameraFrame, LinearLayout.LayoutParams(-1, 0, 1f))

        statusText = label("Камера готова · наведи на экран ТВ", 13f, Color.rgb(57, 185, 255))
        statusText.setPadding(0, dp(10), 0, dp(8))
        root.addView(statusText)

        startButton = Button(this).apply {
            text = "НАЧАТЬ ПЕРЕВОД"
            isAllCaps = false
            setTextColor(Color.WHITE)
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(20, 132, 205))
            setOnClickListener { toggleTranslation() }
        }
        root.addView(startButton, LinearLayout.LayoutParams(-1, dp(52)))

        val speedRow = settingRow("Скорость речи", "0.7× — 1.5×")
        speedSeek = SeekBar(this).apply {
            max = 80
            progress = 30
            setOnSeekBarChangeListener(simpleSeek { value ->
                speechRate = 0.7f + value / 100f
                if (ttsReady) tts?.setSpeechRate(speechRate)
            })
        }
        speedRow.addView(speedSeek, LinearLayout.LayoutParams(-1, dp(32)))
        root.addView(speedRow)

        val volumeRow = settingRow("Громкость перевода", "0–100%")
        volumeSeek = SeekBar(this).apply {
            max = 100
            progress = 90
            setOnSeekBarChangeListener(simpleSeek { value -> speechVolume = value / 100f })
        }
        volumeRow.addView(volumeSeek, LinearLayout.LayoutParams(-1, dp(32)))
        root.addView(volumeRow)
        setContentView(root)
    }

    private fun settingRow(title: String, hint: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(2), dp(8), dp(2), 0)
        addView(LinearLayout(this@MainActivity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label(title, 13f, Color.WHITE), LinearLayout.LayoutParams(0, -2, 1f))
            addView(label(hint, 11f, Color.rgb(115, 135, 157)))
        })
    }

    private fun simpleSeek(action: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { if (fromUser) action(progress) }
        override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
        override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
    }

    private fun toggleTranslation() {
        running = !running
        if (running) {
            startButton.text = "ОСТАНОВИТЬ ПЕРЕВОД"
            showStatus("Сканирую субтитры…")
        } else {
            startButton.text = "НАЧАТЬ ПЕРЕВОД"
            showStatus("Перевод остановлен")
            tts?.stop()
        }
    }

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(cameraExecutor, ::analyzeFrame)
                analysisUseCase = analysis
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                showStatus("Камера готова · наведи на субтитры ТВ")
            } catch (_: Exception) {
                showStatus("Не удалось запустить камеру")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyzeFrame(proxy: ImageProxy) {
        if (!running || !processing.compareAndSet(false, true)) {
            proxy.close()
            return
        }
        val mediaImage = proxy.image
        if (mediaImage == null) {
            processing.set(false)
            proxy.close()
            return
        }
        val image = InputImage.fromMediaImage(mediaImage, proxy.imageInfo.rotationDegrees)
        recognizer.process(image)
            .addOnSuccessListener { result ->
                val candidate = result.textBlocks
                    .filter { block -> block.boundingBox?.centerY()?.let { it > proxy.height * 0.52f } == true }
                    .sortedBy { it.boundingBox?.top ?: 0 }
                    .joinToString(" ") { it.text.trim() }
                    .trim()
                if (candidate.length >= 2 && deduplicator.shouldAccept(candidate, System.currentTimeMillis())) {
                    runOnUiThread { sourceText.text = candidate }
                    translateAndSpeak(candidate)
                }
            }
            .addOnFailureListener { showStatus("Не удалось распознать текст — удерживай камеру ровнее") }
            .addOnCompleteListener {
                processing.set(false)
                proxy.close()
            }
    }

    private fun translateAndSpeak(text: String) {
        languageIdentifier.identifyLanguage(text)
            .addOnSuccessListener { languageCode ->
                if (languageCode == "und") {
                    showStatus("Не удалось определить язык субтитров")
                    return@addOnSuccessListener
                }
                if (languageCode == "ru") {
                    runOnUiThread { translatedText.text = text }
                    return@addOnSuccessListener
                }
                val source = toTranslateLanguage(languageCode)
                if (source == null) {
                    showStatus("Язык $languageCode пока не поддерживается")
                    return@addOnSuccessListener
                }
                val translator = getTranslator(source, languageCode) ?: return@addOnSuccessListener
                showStatus("Подготовка перевода: $languageCode → русский")
                translator.downloadModelIfNeeded()
                    .addOnSuccessListener {
                        translator.translate(text)
                            .addOnSuccessListener { translated ->
                                runOnUiThread {
                                    translatedText.text = translated
                                    showStatus("Перевод готов · озвучиваю")
                                    speak(translated)
                                }
                            }
                            .addOnFailureListener { showStatus("Ошибка перевода. Проверь подключение к интернету") }
                    }
                    .addOnFailureListener { showStatus("Не удалось загрузить языковую модель") }
            }
            .addOnFailureListener { showStatus("Не удалось определить язык") }
    }

    private fun getTranslator(language: String, languageCode: String): Translator? {
        if (activeSourceLanguage == languageCode && activeTranslator != null) return activeTranslator
        activeTranslator?.close()
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(language)
            .setTargetLanguage(TranslateLanguage.RUSSIAN)
            .build()
        return Translation.getClient(options).also {
            activeTranslator = it
            activeSourceLanguage = languageCode
        }
    }

    private fun toTranslateLanguage(code: String): String? = when (code.lowercase(Locale.ROOT)) {
        "en" -> TranslateLanguage.ENGLISH
        "de" -> TranslateLanguage.GERMAN
        "fr" -> TranslateLanguage.FRENCH
        "es" -> TranslateLanguage.SPANISH
        "it" -> TranslateLanguage.ITALIAN
        "pt" -> TranslateLanguage.PORTUGUESE
        "nl" -> TranslateLanguage.DUTCH
        "pl" -> TranslateLanguage.POLISH
        "uk" -> TranslateLanguage.UKRAINIAN
        "tr" -> TranslateLanguage.TURKISH
        "ja" -> TranslateLanguage.JAPANESE
        "ko" -> TranslateLanguage.KOREAN
        "zh" -> TranslateLanguage.CHINESE
        "ar" -> TranslateLanguage.ARABIC
        "hi" -> TranslateLanguage.HINDI
        else -> null
    }

    private fun speak(text: String) {
        if (!ttsReady || text.isBlank() || speechVolume <= 0f) return
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, speechVolume) }
        tts?.speak(text, TextToSpeech.QUEUE_ADD, params, "dub-${System.currentTimeMillis()}")
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("ru", "RU"))
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
            tts?.setSpeechRate(speechRate)
            if (!ttsReady) showStatus("Установи русский голос в настройках синтеза речи Android")
        } else {
            showStatus("Системный синтез речи недоступен")
        }
    }

    private fun showStatus(message: String) {
        runOnUiThread { if (::statusText.isInitialized) statusText.text = message }
    }

    private fun label(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun rounded(color: Int, radiusDp: Int) = android.graphics.drawable.GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        analysisUseCase?.clearAnalyzer()
        cameraExecutor.shutdown()
        activeTranslator?.close()
        recognizer.close()
        languageIdentifier.close()
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
