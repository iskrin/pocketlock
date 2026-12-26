package pl.iskri.pocketlock

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

class AppearanceActivity : Activity() {

    private lateinit var preview: LockOverlayView
    private lateinit var previewContainer: FrameLayout
    private lateinit var sbBgX: SliderBinding
    private lateinit var sbBgY: SliderBinding
    private var previewScale = 1f
    private var screenW = 1
    private var screenH = 1
    private var tab = TAB_BACKGROUND
    private var updating = false

    private class SliderBinding(
        val seekBar: SeekBar,
        val label: TextView,
        val labelText: String,
        val min: Float,
        val max: Float,
        val format: (Float) -> String,
        val get: () -> Float
    )

    private val paletteColumns: Int by lazy {
        ((resources.displayMetrics.widthPixels - dp(96)) / dp(42)).coerceAtLeast(4)
    }

    private val sliderBindings = mutableListOf<SliderBinding>()

    private val scaleDetector by lazy {
        ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (tab == TAB_BACKGROUND) {
                    Prefs.setBackgroundScale(
                        this@AppearanceActivity,
                        (Prefs.backgroundScale(this@AppearanceActivity) * detector.scaleFactor)
                            .coerceIn(0.5f, 3f)
                    )
                } else {
                    Prefs.setDotScale(
                        this@AppearanceActivity,
                        (Prefs.dotScale(this@AppearanceActivity) * detector.scaleFactor)
                            .coerceIn(0.3f, 3f)
                    )
                }
                refreshPreview()
                return true
            }
        })
    }

    private val gestureDetector by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float
            ): Boolean {
                if (scaleDetector.isInProgress || previewScale <= 0f) return true
                if (tab == TAB_BACKGROUND) {
                    val range = LockAppearance.backgroundPanRangePx(preview, this@AppearanceActivity)
                    var x = Prefs.backgroundOffsetX(this@AppearanceActivity)
                    var y = Prefs.backgroundOffsetY(this@AppearanceActivity)
                    if (range.first > 0f) {
                        x = (x - distanceX / previewScale / range.first).coerceIn(-1f, 1f)
                    }
                    if (range.second > 0f) {
                        y = (y - distanceY / previewScale / range.second).coerceIn(-1f, 1f)
                    }
                    Prefs.setBackgroundOffset(this@AppearanceActivity, x, y)
                } else {
                    val fx = -distanceX / previewScale / screenW
                    val fy = -distanceY / previewScale / screenH
                    Prefs.setDotCenter(
                        this@AppearanceActivity,
                        (Prefs.dotCenterX(this@AppearanceActivity) + fx).coerceIn(0f, 1f),
                        (Prefs.dotCenterY(this@AppearanceActivity) + fy).coerceIn(0f, 1f)
                    )
                }
                refreshPreview()
                return true
            }
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.applyTopBarDefaultsAfterUpdate(this)
        setContentView(R.layout.activity_appearance)

        screenW = resources.displayMetrics.widthPixels
        screenH = resources.displayMetrics.heightPixels

        previewContainer = findViewById(R.id.preview_container)

        preview = LayoutInflater.from(this)
            .inflate(R.layout.activity_lock, previewContainer, false) as LockOverlayView
        preview.interactive = false
        preview.pivotX = 0f
        preview.pivotY = 0f
        preview.setOnTouchListener { view, event ->
            if (tab == TAB_BACKGROUND && Prefs.useSystemWallpaper(this)) {
                return@setOnTouchListener false
            }
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                view.parent?.requestDisallowInterceptTouchEvent(true)
            }
            scaleDetector.onTouchEvent(event)
            gestureDetector.onTouchEvent(event)
            true
        }
        previewContainer.addView(preview, FrameLayout.LayoutParams(screenW, screenH))

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val content = findViewById<FrameLayout>(R.id.tabs_content)
            content.setOnApplyWindowInsetsListener { view, insets ->
                val gestureBottom = insets.getInsets(WindowInsets.Type.systemGestures()).bottom
                view.setPadding(
                    view.paddingLeft,
                    view.paddingTop,
                    view.paddingRight,
                    dp(72) + gestureBottom
                )
                insets
            }
        }

        findViewById<Button>(R.id.btnTabBackground).setOnClickListener { setTab(TAB_BACKGROUND) }
        findViewById<Button>(R.id.btnTabDots).setOnClickListener { setTab(TAB_DOTS) }
        findViewById<Button>(R.id.btnTabColors).setOnClickListener { setTab(TAB_COLORS) }
        findViewById<Button>(R.id.btnTabTopBar).setOnClickListener { setTab(TAB_TOPBAR) }
        val wallpaper = findViewById<CheckBox>(R.id.cbSystemWallpaper)
        wallpaper.isChecked = Prefs.useSystemWallpaper(this)
        updateBackgroundMode(wallpaper.isChecked)
        wallpaper.setOnCheckedChangeListener { _, checked ->
            Prefs.setUseSystemWallpaper(this, checked)
            updateBackgroundMode(checked)
            refreshPreview()
        }

        val cbTopBar = findViewById<CheckBox>(R.id.cbTopBar)
        cbTopBar.isChecked = Prefs.isTopBarEnabled(this)
        updateTopBarOptions(cbTopBar.isChecked)
        cbTopBar.setOnCheckedChangeListener { _, checked ->
            Prefs.setTopBarEnabled(this, checked)
            updateTopBarOptions(checked)
            refreshPreview()
        }

        val cbTopBarClock = findViewById<CheckBox>(R.id.cbTopBarClock)
        cbTopBarClock.isChecked = Prefs.isTopBarClockEnabled(this)
        cbTopBarClock.setOnCheckedChangeListener { _, checked ->
            Prefs.setTopBarClockEnabled(this, checked)
            refreshPreview()
        }

        val clockFormatValues = arrayOf(
            Prefs.CLOCK_FORMAT_SYSTEM,
            Prefs.CLOCK_FORMAT_24,
            Prefs.CLOCK_FORMAT_12
        )
        val clockFormatLabels = arrayOf(
            getString(R.string.appearance_topbar_clock_system),
            getString(R.string.appearance_topbar_clock_24),
            getString(R.string.appearance_topbar_clock_12)
        )
        val clockFormatSpinner = findViewById<Spinner>(R.id.spTopBarClockFormat)
        clockFormatSpinner.adapter = ArrayAdapter(
            this,
            R.layout.spinner_item,
            clockFormatLabels
        ).apply {
            setDropDownViewResource(R.layout.spinner_dropdown_item)
        }
        val clockFormatIndex = clockFormatValues.indexOf(Prefs.topBarClockFormat(this))
        clockFormatSpinner.setSelection(if (clockFormatIndex >= 0) clockFormatIndex else 0)
        clockFormatSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                Prefs.setTopBarClockFormat(this@AppearanceActivity, clockFormatValues[position])
                refreshPreview()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {
            }
        }

        findViewById<Button>(R.id.btnResetTopBar).setOnClickListener {
            Prefs.resetTopBar(this)
            recreate()
        }

        findViewById<Button>(R.id.btnChooseImage).setOnClickListener { pickImage() }
        findViewById<Button>(R.id.btnRemoveImage).setOnClickListener { removeImage() }

        findViewById<Button>(R.id.btnResetBackground).setOnClickListener {
            Prefs.resetBackgroundTransform(this)
            refreshPreview()
        }

        findViewById<Button>(R.id.btnResetDots).setOnClickListener {
            Prefs.resetDotTransform(this)
            refreshPreview()
        }
        findViewById<Button>(R.id.btnResetAppearance).setOnClickListener {
            Prefs.resetAppearance(this)
            recreate()
        }

        buildSliders()
        buildColorEditors()

        previewContainer.post {
            layoutPreview()
            refreshPreview()
        }
    }

    override fun onResume() {
        super.onResume()
        layoutPreview()
        refreshPreview()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_IMAGE && resultCode == RESULT_OK) {
            data?.data?.let { importImage(it) }
        }
    }

    private fun setTab(newTab: Int) {
        tab = newTab
        findViewById<View>(R.id.tab_background).visibility =
            if (newTab == TAB_BACKGROUND) View.VISIBLE else View.GONE
        findViewById<View>(R.id.tab_dots).visibility =
            if (newTab == TAB_DOTS) View.VISIBLE else View.GONE
        findViewById<View>(R.id.tab_colors).visibility =
            if (newTab == TAB_COLORS) View.VISIBLE else View.GONE
        findViewById<View>(R.id.tab_topbar).visibility =
            if (newTab == TAB_TOPBAR) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.btnTabBackground).alpha =
            if (newTab == TAB_BACKGROUND) 1f else 0.5f
        findViewById<Button>(R.id.btnTabDots).alpha =
            if (newTab == TAB_DOTS) 1f else 0.5f
        findViewById<Button>(R.id.btnTabColors).alpha =
            if (newTab == TAB_COLORS) 1f else 0.5f
        findViewById<Button>(R.id.btnTabTopBar).alpha =
            if (newTab == TAB_TOPBAR) 1f else 0.5f
        findViewById<TextView>(R.id.tvHint).text = when (newTab) {
            TAB_BACKGROUND -> getString(
                if (Prefs.useSystemWallpaper(this)) R.string.appearance_hint_wallpaper
                else R.string.appearance_hint_background
            )
            TAB_DOTS -> getString(R.string.appearance_hint_dots)
            TAB_TOPBAR -> getString(R.string.appearance_hint_topbar)
            else -> getString(R.string.appearance_hint_colors)
        }
    }

    private fun updateBackgroundMode(wallpaper: Boolean) {
        val visibility = if (wallpaper) View.GONE else View.VISIBLE
        findViewById<View>(R.id.image_buttons).visibility = visibility
        findViewById<View>(R.id.background_sliders).visibility = visibility
        findViewById<View>(R.id.btnResetBackground).visibility = visibility
        setTab(tab)

        val flag = WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER
        window.setFlags(if (wallpaper) flag else 0, flag)
        window.setBackgroundDrawableResource(
            if (wallpaper) android.R.color.transparent else R.color.app_background
        )
        preview.setBackgroundColor(if (wallpaper) Color.TRANSPARENT else Color.BLACK)
        previewContainer.background.alpha = if (wallpaper) 0 else 255

        // Android renders the wallpaper at window size. Leave only the scaled preview
        // transparent so the settings and the space on either side stay legible.
        val root = findViewById<View>(R.id.appearance_root)
        root.background = if (wallpaper) object : ColorDrawable(getColor(R.color.app_background)) {
            override fun draw(canvas: Canvas) {
                val left = previewContainer.left + preview.translationX
                val top = previewContainer.top.toFloat()
                val save = canvas.save()
                canvas.clipOutRect(
                    left, top, left + screenW * previewScale, top + screenH * previewScale
                )
                super.draw(canvas)
                canvas.restoreToCount(save)
            }
        } else null
    }

    private fun updateTopBarOptions(enabled: Boolean) {
        findViewById<View>(R.id.topbar_options).visibility =
            if (enabled) View.VISIBLE else View.GONE
    }

    private fun layoutPreview() {
        val available = previewContainer.width
        if (available <= 0) return
        val maxHeight = (screenH * 0.45f).roundToInt()
        var scale = available.toFloat() / screenW
        if ((screenH * scale).roundToInt() > maxHeight) {
            scale = maxHeight.toFloat() / screenH
        }
        previewScale = scale
        val finalW = (screenW * scale).roundToInt()
        val finalH = (screenH * scale).roundToInt()
        val params = previewContainer.layoutParams
        if (params.height != finalH) {
            params.height = finalH
            previewContainer.layoutParams = params
        }
        preview.scaleX = scale
        preview.scaleY = scale
        preview.translationX = (available - finalW) / 2f
        preview.translationY = 0f
        findViewById<View>(R.id.appearance_root).invalidate()
    }

    private fun refreshPreview() {
        LockAppearance.apply(preview, this)
        preview.setPreviewState(1)
        val range = LockAppearance.backgroundPanRangePx(preview, this)
        if (::sbBgX.isInitialized) {
            sbBgX.seekBar.isEnabled = range.first > 0f
        }
        if (::sbBgY.isInitialized) {
            sbBgY.seekBar.isEnabled = range.second > 0f
        }
        syncSliders()
    }

    private fun buildSliders() {
        val background = findViewById<LinearLayout>(R.id.background_sliders)
        val dots = findViewById<LinearLayout>(R.id.dots_sliders)

        addSlider(background, getString(R.string.appearance_bg_zoom), 0.5f, 3f,
            { Prefs.backgroundScale(this) }) { value ->
            Prefs.setBackgroundScale(this, value)
            refreshPreview()
        }
        sbBgX = addSlider(background, getString(R.string.appearance_bg_x), -1f, 1f,
            { Prefs.backgroundOffsetX(this) }) { value ->
            Prefs.setBackgroundOffset(this, value, Prefs.backgroundOffsetY(this))
            refreshPreview()
        }
        sbBgY = addSlider(background, getString(R.string.appearance_bg_y), -1f, 1f,
            { Prefs.backgroundOffsetY(this) }) { value ->
            Prefs.setBackgroundOffset(this, Prefs.backgroundOffsetX(this), value)
            refreshPreview()
        }

        addSlider(dots, getString(R.string.appearance_dot_size), 0.3f, 3f,
            { Prefs.dotScale(this) }) { value ->
            Prefs.setDotScale(this, value)
            refreshPreview()
        }
        addSlider(dots, getString(R.string.appearance_dot_spacing), 0f, 2f,
            { Prefs.dotSpacing(this) }) { value ->
            Prefs.setDotSpacing(this, value)
            refreshPreview()
        }
        addSlider(dots, getString(R.string.appearance_dot_x), 0f, 1f,
            { Prefs.dotCenterX(this) }) { value ->
            Prefs.setDotCenter(this, value, Prefs.dotCenterY(this))
            refreshPreview()
        }
        addSlider(dots, getString(R.string.appearance_dot_y), 0f, 1f,
            { Prefs.dotCenterY(this) }) { value ->
            Prefs.setDotCenter(this, Prefs.dotCenterX(this), value)
            refreshPreview()
        }

        val topBar = findViewById<LinearLayout>(R.id.topbar_sliders)
        addSlider(topBar, getString(R.string.appearance_topbar_size), 1f, 2f,
            { (Prefs.topBarScale(this) + 0.5f).coerceIn(1f, 2f) }) { value ->
            Prefs.setTopBarScale(this, value - 0.5f)
            refreshPreview()
        }
        addSlider(
            parent = topBar,
            labelText = getString(R.string.appearance_topbar_margin_top),
            min = 0f,
            max = 200f,
            getValue = { Prefs.topBarMarginTop(this) },
            format = { "${it.roundToInt()} dp" },
            onChange = { value ->
                Prefs.setTopBarMarginTop(this, value)
                refreshPreview()
            }
        )
        addSlider(
            parent = topBar,
            labelText = getString(R.string.appearance_topbar_margin_right),
            min = 0f,
            max = 200f,
            getValue = { Prefs.topBarMarginRight(this) },
            format = { "${it.roundToInt()} dp" },
            onChange = { value ->
                Prefs.setTopBarMarginRight(this, value)
                refreshPreview()
            }
        )
        addSlider(
            parent = topBar,
            labelText = getString(R.string.appearance_topbar_margin_left),
            min = 0f,
            max = 200f,
            getValue = { Prefs.topBarMarginLeft(this) },
            format = { "${it.roundToInt()} dp" },
            onChange = { value ->
                Prefs.setTopBarMarginLeft(this, value)
                refreshPreview()
            }
        )
    }

    private fun buildColorEditors() {
        buildColorEditor(findViewById(R.id.active_color_sliders), Prefs.dotActiveColor(this)) {
            Prefs.setDotActiveColor(this, it)
            refreshPreview()
        }
        buildColorEditor(findViewById(R.id.inactive_color_sliders), Prefs.dotInactiveColor(this)) {
            Prefs.setDotInactiveColor(this, it)
            refreshPreview()
        }
        buildColorEditor(
            findViewById(R.id.topbar_background_sliders),
            Prefs.topBarBackgroundColor(this)
        ) {
            Prefs.setTopBarBackgroundColor(this, it)
            refreshPreview()
        }
        buildColorEditor(
            findViewById(R.id.topbar_text_sliders),
            Prefs.topBarTextColor(this)
        ) {
            Prefs.setTopBarTextColor(this, it)
            refreshPreview()
        }
    }

    private fun buildColorEditor(
        parent: LinearLayout,
        initialColor: Int,
        onChange: (Int) -> Unit
    ) {
        var current = initialColor

        val palette = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        parent.addView(palette)

        fun rebuildPalette() {
            palette.removeAllViews()
            val base = current and 0x00FFFFFF
            var row: LinearLayout? = null
            PALETTE.forEachIndexed { index, color ->
                if (index % paletteColumns == 0) {
                    row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    palette.addView(row)
                }
                val swatch = View(this)
                val size = dp(36)
                swatch.layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    marginStart = dp(3)
                    marginEnd = dp(3)
                    topMargin = dp(3)
                    bottomMargin = dp(3)
                }
                val selected = (color and 0x00FFFFFF) == base
                swatch.background = swatchDrawable(color, selected)
                if (selected) {
                    swatch.scaleX = 1.15f
                    swatch.scaleY = 1.15f
                }
                swatch.setOnClickListener {
                    current = withAlpha(color, Color.alpha(current))
                    onChange(current)
                    rebuildPalette()
                }
                row?.addView(swatch)
            }
        }

        addSlider(
            parent,
            getString(R.string.appearance_alpha),
            0f,
            1f,
            { Color.alpha(current) / 255f },
            false,
            { "${(it * 100f).roundToInt()}%" }
        ) { value ->
            current = withAlpha(current, (value * 255f).roundToInt())
            onChange(current)
        }

        rebuildPalette()
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)

    private fun swatchDrawable(color: Int, selected: Boolean): GradientDrawable {
        val ring = when {
            selected && isLight(color) -> 0xFF222222.toInt()
            selected -> 0xFFFFFFFF.toInt()
            else -> 0x33FFFFFF
        }
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(if (selected) dp(3) else dp(1), ring)
        }
    }

    private fun isLight(color: Int): Boolean {
        val r = Color.red(color) / 255f
        val g = Color.green(color) / 255f
        val b = Color.blue(color) / 255f
        return 0.299f * r + 0.587f * g + 0.114f * b > 0.6f
    }

    private fun addSlider(
        parent: LinearLayout,
        labelText: String,
        min: Float,
        max: Float,
        getValue: () -> Float,
        register: Boolean = true,
        format: (Float) -> String = { formatValue(it) },
        onChange: (Float) -> Unit
    ): SliderBinding {
        val label = TextView(this).apply {
            setTextColor(0xFFCCCCCC.toInt())
            textSize = 14f
            setPadding(0, dp(12), 0, 0)
        }
        val seekBar = SeekBar(this).apply { this.max = SLIDER_STEPS.toInt() }
        val binding = SliderBinding(seekBar, label, labelText, min, max, format, getValue)
        if (register) {
            sliderBindings += binding
        }
        seekBar.progress = progressFor(min, max, getValue())
        label.text = "$labelText: ${format(getValue())}"
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser || updating) return
                val value = valueFor(min, max, progress)
                label.text = "$labelText: ${format(value)}"
                onChange(value)
            }

            override fun onStartTrackingTouch(bar: SeekBar?) {}

            override fun onStopTrackingTouch(bar: SeekBar?) {}
        })
        parent.addView(label)
        parent.addView(seekBar)
        return binding
    }

    private fun syncSliders() {
        updating = true
        for (binding in sliderBindings) {
            val value = binding.get()
            binding.seekBar.progress = progressFor(binding.min, binding.max, value)
            binding.label.text = "${binding.labelText}: ${binding.format(value)}"
        }
        updating = false
    }

    private fun progressFor(min: Float, max: Float, value: Float): Int =
        (((value - min) / (max - min)) * SLIDER_STEPS).roundToInt()
            .coerceIn(0, SLIDER_STEPS.toInt())

    private fun valueFor(min: Float, max: Float, progress: Int): Float =
        min + (max - min) * progress / SLIDER_STEPS

    private fun formatValue(value: Float): String =
        if (value >= 10f) value.roundToInt().toString() else "%.2f".format(value)

    private fun pickImage() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
        try {
            startActivityForResult(intent, PICK_IMAGE)
        } catch (_: Exception) {
            Toast.makeText(this, R.string.appearance_import_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun importImage(uri: Uri) {
        Toast.makeText(this, R.string.appearance_processing, Toast.LENGTH_SHORT).show()
        Thread {
            val bitmap = prepareBitmap(uri)
            val saved = bitmap != null && saveBackground(bitmap)
            bitmap?.recycle()
            runOnUiThread {
                if (!saved) {
                    Toast.makeText(this, R.string.appearance_import_failed, Toast.LENGTH_SHORT)
                        .show()
                    return@runOnUiThread
                }
                Prefs.setBackgroundEnabled(this, true)
                Prefs.setBackgroundScale(this, 1f)
                Prefs.setBackgroundOffset(this, 0f, 0f)
                LockAppearance.invalidateCache()
                refreshPreview()
            }
        }.start()
    }

    private fun prepareBitmap(uri: Uri): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            while (bounds.outWidth / sample > MAX_DIMENSION ||
                bounds.outHeight / sample > MAX_DIMENSION) {
                sample *= 2
            }

            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            var bitmap = contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            } ?: return null

            val orientation = try {
                contentResolver.openInputStream(uri)?.use { input ->
                    ExifInterface(input).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                } ?: ExifInterface.ORIENTATION_NORMAL
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }
            bitmap = rotateBitmap(bitmap, orientation)
            bitmap
        } catch (_: Throwable) {
            null
        }
    }

    private fun rotateBitmap(source: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return source
        }
        return try {
            val rotated = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
            if (rotated != source) {
                source.recycle()
            }
            rotated
        } catch (_: Throwable) {
            source
        }
    }

    private fun saveBackground(bitmap: Bitmap): Boolean {
        return try {
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSLESS
            } else {
                Bitmap.CompressFormat.PNG
            }
            LockAppearance.backgroundFile(this).outputStream().use { out ->
                bitmap.compress(format, 100, out)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun removeImage() {
        Prefs.setBackgroundEnabled(this, false)
        LockAppearance.deleteBackground(this)
        LockAppearance.invalidateCache()
        refreshPreview()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private companion object {
        const val PICK_IMAGE = 1
        const val TAB_BACKGROUND = 0
        const val TAB_DOTS = 1
        const val TAB_COLORS = 2
        const val TAB_TOPBAR = 3
        const val SLIDER_STEPS = 1000f
        const val MAX_DIMENSION = 4096

        val PALETTE = intArrayOf(
            0xFFFFFFFF.toInt(),
            0xFFB0BEC5.toInt(),
            0xFF78909C.toInt(),
            0xFF455A64.toInt(),
            0xFF000000.toInt(),
            0xFFF44336.toInt(),
            0xFFFF9800.toInt(),
            0xFFFFC107.toInt(),
            0xFFFFEB3B.toInt(),
            0xFF8BC34A.toInt(),
            0xFF4CAF50.toInt(),
            0xFF009688.toInt(),
            0xFF00BCD4.toInt(),
            0xFF2196F3.toInt(),
            0xFF3F51B5.toInt(),
            0xFF9C27B0.toInt(),
            0xFFE91E63.toInt(),
            0xFFFF4081.toInt()
        )
    }
}
