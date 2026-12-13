package br.fantasmacam

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.Switch
import android.widget.Button
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.exifinterface.media.ExifInterface
import br.fantasmacam.engine.Effect
import br.fantasmacam.engine.HauntEngine
import br.fantasmacam.engine.Scene
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.random.Random

class MainActivity : ComponentActivity() {

    private lateinit var preview: ImageView
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var buttons: List<Button>
    private lateinit var resultButtons: List<Button>

    private val worker = Executors.newSingleThreadExecutor()

    private lateinit var effectSpinner: Spinner
    private lateinit var keepColors: Switch
    private lateinit var intensity: SeekBar

    /** A foto exatamente como foi tirada (só corrigida a rotação). */
    private var original: Bitmap? = null
    private var scene: Scene? = null
    private var haunted: Bitmap? = null
    private var effect: Effect? = null
    private var seed = 0

    private val imagesDir by lazy { File(cacheDir, "images").apply { mkdirs() } }
    private val captureFile by lazy { File(imagesDir, "captura.jpg") }

    private fun fileUri(file: File): Uri =
        FileProvider.getUriForFile(this, "$packageName.fileprovider", file)

    private val takePicture =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
            if (ok && captureFile.length() > 0) loadAndHaunt(fileUri(captureFile))
            else setStatus("Nenhuma foto tirada.")
        }

    private val pickImage =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) loadAndHaunt(uri)
        }

    private val storagePermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) save() else toast("Sem permissão para salvar na galeria.")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val root = findViewById<View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }

        preview = findViewById(R.id.preview)
        status = findViewById(R.id.status)
        progress = findViewById(R.id.progress)
        val btnCamera = findViewById<Button>(R.id.btnCamera)
        val btnGallery = findViewById<Button>(R.id.btnGallery)
        val btnAgain = findViewById<Button>(R.id.btnAgain)
        val btnSave = findViewById<Button>(R.id.btnSave)
        val btnShare = findViewById<Button>(R.id.btnShare)
        effectSpinner = findViewById(R.id.effect)
        keepColors = findViewById(R.id.keepColors)
        intensity = findViewById(R.id.intensity)
        buttons = listOf(btnCamera, btnGallery, btnAgain, btnSave, btnShare)
        resultButtons = listOf(btnAgain, btnSave, btnShare)

        btnCamera.setOnClickListener { openCamera() }
        btnGallery.setOnClickListener { pickImage.launch("image/*") }
        btnAgain.setOnClickListener { render(reroll = true) }

        val labels = listOf(getString(R.string.random_effect)) + Effect.entries.map { it.label }
        effectSpinner.adapter = ArrayAdapter(this, R.layout.spinner_item, labels).apply {
            setDropDownViewResource(R.layout.spinner_item)
        }
        effectSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (scene != null) render(reroll = true)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        keepColors.setOnCheckedChangeListener { _, _ -> if (scene != null) render(reroll = false) }
        intensity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {}
            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) { if (scene != null) render(reroll = false) }
        })
        setupCompare()
        btnSave.setOnClickListener { requestSave() }
        btnShare.setOnClickListener { share() }
    }

    override fun onDestroy() {
        super.onDestroy()
        worker.shutdownNow()
    }

    // ---------------------------------------------------------------- foto

    private fun openCamera() {
        try {
            captureFile.delete()
            takePicture.launch(fileUri(captureFile))
        } catch (e: ActivityNotFoundException) {
            toast("Nenhum app de câmera encontrado.")
        }
    }

    private fun loadAndHaunt(uri: Uri) {
        runInBackground("Revelando a foto…") {
            val bmp = decode(uri)
            runOnUiThread { setStatus("Procurando quem está na foto…") }
            val sc = SceneBuilder.build(bmp)
            return@runInBackground {
                original?.let { if (it !== bmp) it.recycle() }
                original = bmp
                scene = sc
                effect = null
                render(reroll = true)
            }
        }
    }

    /** Efeito escolhido na lista (null = aleatório). */
    private fun chosenEffect(): Effect? {
        val pos = effectSpinner.selectedItemPosition
        return if (pos <= 0) null else Effect.entries[pos - 1]
    }

    private fun render(reroll: Boolean) {
        val sc = scene ?: return
        val available = HauntEngine.available(sc)
        if (reroll || effect == null) {
            seed = Random.nextInt()
            val chosen = chosenEffect()
            effect = when {
                chosen != null && chosen in available -> chosen
                else -> {
                    if (chosen != null) {
                        toast(if (chosen.needsFace) "Esse efeito precisa de um rosto na foto." else "Esse efeito precisa de uma pessoa na foto.")
                    }
                    val options = available.filter { it != effect }.ifEmpty { available }
                    options[Random.nextInt(options.size)]
                }
            }
        }
        val eff = effect ?: return
        val keep = keepColors.isChecked
        // 0..100 -> 0,5x..1,6x (meio = normal)
        val gain = if (intensity.progress <= 50) 0.5f + intensity.progress / 100f else 1f + (intensity.progress - 50) / 50f * 0.6f
        val s = seed
        runInBackground("Invocando…") {
            val bmp = SceneBuilder.toBitmap(HauntEngine.render(sc, eff, keep, s, gain))
            return@runInBackground { show(bmp, eff) }
        }
    }

    private fun show(result: Bitmap, kind: Effect) {
        val old = haunted
        haunted = result
        preview.setImageBitmap(result)
        if (old != null && old !== result) old.recycle()
        resultButtons.forEach { it.isEnabled = true }
        setStatus("${kind.label} · ${getString(R.string.hold_hint)}")
    }

    /** Segurar a foto mostra a original, para comparar. */
    @SuppressLint("ClickableViewAccessibility")
    private fun setupCompare() {
        preview.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { original?.let { preview.setImageBitmap(it) }; true }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { haunted?.let { preview.setImageBitmap(it) }; true }
                else -> true
            }
        }
    }

    /** Lê a foto em tamanho real (só reduz acima de 4096 px) e corrige a rotação da câmera. */
    private fun decode(uri: Uri): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > 4096) sample *= 2

        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = openStream(uri).use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw IOException("Não foi possível ler a imagem.")

        val orientation = try {
            openStream(uri).use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
        }
        return if (m.isIdentity) bmp
        else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }

    private fun openStream(uri: Uri) =
        contentResolver.openInputStream(uri) ?: throw IOException("Não foi possível abrir a imagem.")

    // ---------------------------------------------------------------- salvar / enviar

    private fun requestSave() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            save()
        }
    }

    private fun save() {
        val bmp = haunted ?: return
        runInBackground("Salvando…") {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "fantasma_${System.currentTimeMillis()}.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/FantasmaCam")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Não foi possível criar o arquivo.")
            (contentResolver.openOutputStream(uri) ?: throw IOException("Não foi possível gravar.")).use {
                bmp.compress(Bitmap.CompressFormat.JPEG, 95, it)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                contentResolver.update(uri, values, null, null)
            }
            return@runInBackground {
                setStatus("Salvo em Imagens/FantasmaCam 👻")
                toast("Foto salva na galeria!")
            }
        }
    }

    private fun share() {
        val bmp = haunted ?: return
        runInBackground("Preparando…") {
            val file = File(imagesDir, "assombrada.jpg")
            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            val uri = fileUri(file)
            return@runInBackground {
                setStatus("${effect?.label ?: ""} · ${getString(R.string.hold_hint)}")
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "image/jpeg"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(send, "Enviar foto assombrada"))
            }
        }
    }

    // ---------------------------------------------------------------- auxiliares

    /** Executa [task] fora da tela principal; o que ele devolve roda depois na tela. */
    private fun runInBackground(message: String, task: () -> (() -> Unit)) {
        setBusy(true, message)
        worker.execute {
            val onUi: () -> Unit = try {
                task()
            } catch (e: Throwable) {
                { toast("Erro: ${e.message ?: e.javaClass.simpleName}"); setStatus(getString(R.string.hint)) }
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                setBusy(false, null)
                onUi()
            }
        }
    }

    private fun setBusy(busy: Boolean, message: String?) {
        progress.visibility = if (busy) View.VISIBLE else View.GONE
        buttons.forEach { it.isEnabled = !busy && (it !in resultButtons || haunted != null) }
        if (message != null) setStatus(message)
    }

    private fun setStatus(text: String) {
        status.text = text
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
}
