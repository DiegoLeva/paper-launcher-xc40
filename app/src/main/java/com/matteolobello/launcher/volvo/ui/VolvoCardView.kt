package com.matteolobello.launcher.volvo.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.util.AttributeSet
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.cardview.widget.CardView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.matteolobello.launcher.R
import com.matteolobello.launcher.ui.view.WorkspaceLayout
import com.matteolobello.launcher.volvo.VolvoModule
import com.matteolobello.launcher.volvo.api.CommandOutcome
import com.matteolobello.launcher.volvo.api.CommandResult
import com.matteolobello.launcher.volvo.api.VolvoCommand
import com.matteolobello.launcher.volvo.auth.AuthState
import com.matteolobello.launcher.volvo.auth.LoginFlow
import com.matteolobello.launcher.volvo.data.RefreshTrigger
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Riquadro Volvo nella home. Sta sopra il WorkspaceLayout: inoltra gli swipe verticali
 * (drawer e tendina), apre il menu con la pressione lunga sulle aree vuote e lascia i tocchi
 * dei pulsanti ai pulsanti.
 */
class VolvoCardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : CardView(context, attrs) {

    private lateinit var activity: AppCompatActivity
    private var module: VolvoModule? = null
    private var runner: CommandRunner? = null
    private var onSwipeUp: Runnable? = null
    private var onSwipeDown: Runnable? = null

    // Viste
    private val header: View
    private val title: TextView
    private val headerLock: ImageView
    private val statusDot: View
    private val subtitle: TextView
    private val updatedBox: View
    private val updatedSpinner: ProgressBar
    private val updatedText: TextView
    private val skeleton: View
    private val skeletonImage: View
    private val notice: View
    private val noticeIcon: ImageView
    private val noticeText: TextView
    private val noticeAction: Button
    private val content: View
    private val imageBox: View
    private val image: ImageView
    private val lockBadge: View
    private val lockIcon: ImageView
    private val energy: View
    private val batteryCol: View
    private val batteryValue: TextView
    private val batteryBar: ProgressBar
    private val batterySub: TextView
    private val energyGap: View
    private val fuelCol: View
    private val fuelValue: TextView
    private val fuelSub: TextView
    private val statusRow: LinearLayout
    private val statusDivider: View
    private val locationBox: View
    private val address: TextView
    private val locationTime: TextView
    private val navigate: Button
    private val details: TextView
    private val commandsRow: LinearLayout
    private val message: TextView

    // Colori
    private val colorOk = color(R.color.volvo_ok)
    private val colorWarn = color(R.color.volvo_warn)
    private val colorError = color(R.color.volvo_error)
    private val colorUnknown = color(R.color.volvo_unknown)
    private val colorSecondary = color(R.color.volvo_text_secondary)
    private val colorAccent = color(R.color.colorAccent)

    // Stato locale della vista
    private var ui: CardUi? = null
    private var configComplete = false
    private val tick = MutableStateFlow(0L)
    private var bitmap: Bitmap? = null
    private var loadedImageUrl: String? = null
    private var addressKey: String? = null
    private var transientMessage: String? = null
    private var transientUntil = 0L
    private var unlockUntil: Long? = null
    private var primaryShown: List<VolvoCommand> = emptyList()
    private var hasOverflowButton = false
    private val buttons = LinkedHashMap<VolvoCommand, HoldCommandButton>()
    private var hideImageForHeight = false
    private var hideDetailsForHeight = false
    /** Oltre le regole di 520/420dp: quante altre parti nascondere perché i pulsanti restino interi. */
    private var extraHidden = 0
    private var lastAvailableHeight = -1
    private val rerender = Runnable { render() }

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            if (e1 == null) return false
            return when (WorkspaceLayout.getSlope(e1.x, e1.y, e2.x, e2.y)) {
                WorkspaceLayout.SWIPE_UP -> { onSwipeUp?.run(); true }
                WorkspaceLayout.SWIPE_DOWN -> { onSwipeDown?.run(); true }
                else -> false
            }
        }

        override fun onLongPress(e: MotionEvent) {
            showCardMenu()
        }
    })

    init {
        LayoutInflater.from(context).inflate(R.layout.view_volvo_card, this, true)
        header = findViewById(R.id.volvo_header)
        title = findViewById(R.id.volvo_title)
        headerLock = findViewById(R.id.volvo_header_lock)
        statusDot = findViewById(R.id.volvo_status_dot)
        subtitle = findViewById(R.id.volvo_subtitle)
        updatedBox = findViewById(R.id.volvo_updated)
        updatedSpinner = findViewById(R.id.volvo_spinner)
        updatedText = findViewById(R.id.volvo_updated_text)
        skeleton = findViewById(R.id.volvo_skeleton)
        skeletonImage = findViewById(R.id.volvo_skeleton_image)
        notice = findViewById(R.id.volvo_notice)
        noticeIcon = findViewById(R.id.volvo_notice_icon)
        noticeText = findViewById(R.id.volvo_notice_text)
        noticeAction = findViewById(R.id.volvo_notice_action)
        content = findViewById(R.id.volvo_content)
        imageBox = findViewById(R.id.volvo_image_container)
        image = findViewById(R.id.volvo_image)
        lockBadge = findViewById(R.id.volvo_lock_badge)
        lockIcon = findViewById(R.id.volvo_lock_icon)
        energy = findViewById(R.id.volvo_energy)
        batteryCol = findViewById(R.id.volvo_battery_col)
        batteryValue = findViewById(R.id.volvo_battery_value)
        batteryBar = findViewById(R.id.volvo_battery_bar)
        batterySub = findViewById(R.id.volvo_battery_sub)
        energyGap = findViewById(R.id.volvo_energy_gap)
        fuelCol = findViewById(R.id.volvo_fuel_col)
        fuelValue = findViewById(R.id.volvo_fuel_value)
        fuelSub = findViewById(R.id.volvo_fuel_sub)
        statusRow = findViewById(R.id.volvo_status_row)
        statusDivider = findViewById(R.id.volvo_status_divider)
        locationBox = findViewById(R.id.volvo_location)
        address = findViewById(R.id.volvo_address)
        locationTime = findViewById(R.id.volvo_location_time)
        navigate = findViewById(R.id.volvo_navigate)
        details = findViewById(R.id.volvo_details)
        commandsRow = findViewById(R.id.volvo_commands)
        message = findViewById(R.id.volvo_message)

        updatedBox.setOnClickListener { manualRefresh() }
        noticeAction.setOnClickListener { onNoticeAction() }
        render(CardStateMapper.map(placeholderInput()))
    }

    /**
     * Collega il riquadro all'activity: va chiamato in onCreate.
     * [onSwipeUp] apre il drawer, [onSwipeDown] la tendina delle notifiche.
     */
    fun attach(activity: AppCompatActivity, onSwipeUp: Runnable?, onSwipeDown: Runnable?) {
        this.activity = activity
        this.onSwipeUp = onSwipeUp
        this.onSwipeDown = onSwipeDown
        val module = VolvoModule.get(activity)
        this.module = module
        runner = CommandRunner(activity, module.repository) { module.repository.snapshot.value.commandAccessibility }

        val config = module.configStore.load()
        configComplete = config.isComplete
        BackgroundRefresh.apply(activity, config.isComplete && config.backgroundRefresh)

        activity.lifecycleScope.launch {
            module.repository.loadCache()
            if (bitmap == null) module.carImageCache.cached()?.let { setBitmap(it) }
        }
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    while (true) {
                        delay(TICK_MILLIS)
                        tick.value = tick.value + 1
                    }
                }
                combine(
                    module.repository.snapshot,
                    module.repository.refreshing,
                    module.repository.lastOutcome,
                    module.auth.state,
                    tick,
                ) { _, _, _, _, _ -> }.collect { render() }
            }
        }
    }

    /** Da onResume della home: rilegge la configurazione e aggiorna se i dati hanno più di 3 minuti. */
    fun refreshIfStale() {
        val module = module ?: return
        configComplete = module.configStore.load().isComplete
        module.auth.reloadState()
        render()
        if (!configComplete || module.auth.state.value !is AuthState.LoggedIn) return
        if (module.repository.isStale()) {
            activity.lifecycleScope.launch { module.repository.refresh(RefreshTrigger.AUTO) }
        }
    }

    // --- disegno ---

    private fun currentInput(): CardInput {
        val module = module ?: return placeholderInput()
        val repo = module.repository
        return CardInput(
            configComplete = configComplete,
            auth = when (module.auth.state.value) {
                AuthState.NotConfigured -> AuthKind.NOT_CONFIGURED
                AuthState.LoggedOut -> AuthKind.LOGGED_OUT
                AuthState.SessionExpired -> AuthKind.SESSION_EXPIRED
                is AuthState.LoggedIn -> AuthKind.LOGGED_IN
            },
            snapshot = repo.snapshot.value,
            refreshing = repo.refreshing.value,
            lastOutcome = repo.lastOutcome.value,
            nowMillis = System.currentTimeMillis(),
            climateStartedAtMillis = repo.climateStartedAtMillis(),
            engineStartedAtMillis = repo.engineStartWindow()?.first,
            engineRunningUntilMillis = repo.engineStartWindow()?.second,
            commandWaitSeconds = repo.commandWaitSeconds(),
            dailyLimitReached = module.callCounter.isSoftLimitReached,
            cooldownUntilMillis = module.rateLimitGate.cooldownUntil(),
        )
    }

    private fun placeholderInput() = CardInput(
        configComplete = false,
        auth = AuthKind.NOT_CONFIGURED,
        snapshot = com.matteolobello.launcher.volvo.data.VehicleSnapshot(),
        refreshing = false,
        lastOutcome = null,
        nowMillis = System.currentTimeMillis(),
    )

    private fun render() {
        render(CardStateMapper.map(currentInput()), module?.repository?.refreshing?.value == true)
    }

    /** Disegna uno stato del riquadro (pubblico per i test di rendering). */
    fun render(ui: CardUi, refreshing: Boolean = false) {
        this.ui = ui
        removeCallbacks(rerender)
        extraHidden = 0

        // Intestazione
        title.text = ui.header.title
        statusDot.visibility = if (ui.header.reachable == null) View.GONE else View.VISIBLE
        statusDot.backgroundTintList = ColorStateList.valueOf(if (ui.header.reachable == true) colorOk else colorUnknown)
        subtitle.text = ui.header.subtitle.orEmpty()
        updatedText.text = ui.header.updatedText.orEmpty()
        updatedText.setTextColor(if (ui.header.updatedStale) colorWarn else colorSecondary)
        updatedSpinner.visibility = if (refreshing) View.VISIBLE else View.GONE
        updatedBox.visibility = if (ui.header.updatedText != null || refreshing) View.VISIBLE else View.GONE
        updatedBox.contentDescription = listOfNotNull(ui.header.updatedText, "tocca per aggiornare").joinToString(", ")

        // Modalità
        skeleton.visibility = if (ui.mode == CardMode.SKELETON) View.VISIBLE else View.GONE
        content.visibility = if (ui.mode == CardMode.CONTENT) View.VISIBLE else View.GONE
        bindNotice(ui.notice)

        if (ui.mode == CardMode.CONTENT) {
            bindImage(ui)
            bindEnergy(ui)
            bindStatuses(ui.statuses)
            bindLocation(ui.location)
            details.text = ui.detailsText.orEmpty()
        }
        applyHeightRules()
        bindCommands(ui.commands)
        bindMessage(ui.commands)
    }

    private fun bindNotice(n: Notice?) {
        if (n == null) {
            notice.visibility = View.GONE
            return
        }
        notice.visibility = View.VISIBLE
        noticeText.text = n.text
        val (iconRes, tint) = levelIcon(n.level)
        noticeIcon.setImageResource(if (n.level == Level.UNKNOWN) R.drawable.ic_volvo_car else iconRes)
        noticeIcon.imageTintList = ColorStateList.valueOf(if (n.level == Level.UNKNOWN) colorSecondary else tint)
        noticeAction.visibility = if (n.action == NoticeAction.NONE) View.GONE else View.VISIBLE
        noticeAction.text = n.actionLabel.orEmpty()
    }

    private fun bindImage(ui: CardUi) {
        val url = ui.imageUrl
        if (url != null && url != loadedImageUrl && ::activity.isInitialized) {
            loadedImageUrl = url
            val module = module ?: return
            activity.lifecycleScope.launch { module.carImageCache.get(url)?.let { setBitmap(it) } }
        }
        val locked = ui.locked
        lockBadge.visibility = if (locked == null) View.GONE else View.VISIBLE
        headerLock.visibility = View.GONE
        if (locked != null) {
            val iconRes = if (locked) R.drawable.ic_volvo_lock else R.drawable.ic_volvo_lock_open
            val tint = if (locked) colorOk else colorError
            lockBadge.backgroundTintList = ColorStateList.valueOf(tint)
            lockIcon.setImageResource(iconRes)
            headerLock.setImageResource(iconRes)
            headerLock.imageTintList = ColorStateList.valueOf(tint)
            val text = if (locked) "Auto bloccata" else "Auto sbloccata"
            lockBadge.contentDescription = text
            headerLock.contentDescription = text
        }
    }

    /** Per i test di rendering e per la cache: immagine dell'auto già pronta. */
    fun setBitmap(value: Bitmap) {
        bitmap = value
        image.setImageBitmap(value)
        applyHeightRules()
    }

    private fun bindEnergy(ui: CardUi) {
        val battery = ui.battery
        val fuel = ui.fuel
        energy.visibility = if (battery == null && fuel == null) View.GONE else View.VISIBLE
        batteryCol.visibility = if (battery != null) View.VISIBLE else View.GONE
        fuelCol.visibility = if (fuel != null) View.VISIBLE else View.GONE
        energyGap.visibility = if (battery != null && fuel != null) View.VISIBLE else View.GONE

        if (battery != null) {
            batteryValue.text = bigNumber(battery.valueText)
            val pct = battery.percent
            batteryBar.visibility = if (pct != null) View.VISIBLE else View.INVISIBLE
            batteryBar.progress = pct ?: 0
            batteryBar.progressTintList = ColorStateList.valueOf(
                when {
                    pct == null -> colorUnknown
                    pct < 15 -> colorError
                    pct < 30 -> colorWarn
                    else -> colorOk
                }
            )
            batterySub.text = battery.lines.joinToString("\n")
            batterySub.visibility = if (battery.lines.isEmpty()) View.GONE else View.VISIBLE
            batteryCol.contentDescription = "Batteria ${battery.valueText}. ${battery.lines.joinToString(". ")}"
        }
        if (fuel != null) {
            fuelValue.text = bigNumber(fuel.valueText)
            fuelSub.text = fuel.lines.joinToString("\n")
            fuelSub.visibility = if (fuel.lines.isEmpty()) View.GONE else View.VISIBLE
            val litres = fuel.valueText.removeSuffix(" l").let { if (it == fuel.valueText) it else "$it litri" }
            fuelCol.contentDescription = "Carburante $litres. ${fuel.lines.joinToString(". ")}"
        }
    }

    /** «86%», «31 l»: unità a metà grandezza accanto al numero. */
    private fun bigNumber(text: String): CharSequence {
        val lastDigit = text.indexOfLast { it.isDigit() }
        if (lastDigit < 0 || lastDigit == text.lastIndex) return text
        return SpannableString(text).apply {
            setSpan(RelativeSizeSpan(0.5f), lastDigit + 1, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun bindStatuses(items: List<StatusItemUi>) {
        while (statusRow.childCount < items.size) {
            val v = LayoutInflater.from(context).inflate(R.layout.item_volvo_status, statusRow, false)
            statusRow.addView(v)
        }
        for (i in 0 until statusRow.childCount) {
            val v = statusRow.getChildAt(i)
            val item = items.getOrNull(i)
            if (item == null) {
                v.visibility = View.GONE
                continue
            }
            v.visibility = View.VISIBLE
            val (iconRes, tint) = levelIcon(item.level)
            v.findViewById<ImageView>(R.id.status_icon).apply {
                setImageResource(iconRes)
                imageTintList = ColorStateList.valueOf(tint)
            }
            v.findViewById<TextView>(R.id.status_label).text = item.label
            v.findViewById<TextView>(R.id.status_value).text = item.value
            v.contentDescription = "${item.detailTitle}: ${item.value}"
            v.setOnClickListener { showStatusSheet(item) }
        }
    }

    /** Solo il contenuto: la visibilità della riga la decide [applyHeightRules]. */
    private fun bindLocation(loc: LocationUi?) {
        if (loc == null) return
        locationTime.text = loc.timeText.orEmpty()
        locationTime.visibility = if (loc.timeText == null) View.GONE else View.VISIBLE
        if (addressKey != loc.coordinatesText) {
            addressKey = loc.coordinatesText
            address.text = loc.coordinatesText
            val module = module
            if (module != null && ::activity.isInitialized) {
                val key = loc.coordinatesText
                activity.lifecycleScope.launch {
                    val text = module.addressResolver.resolve(loc.latitude, loc.longitude)
                    if (text != null && addressKey == key) address.text = text
                }
            }
        }
        navigate.setOnClickListener { openNavigation(loc.latitude, loc.longitude) }
        navigate.contentDescription = "Portami lì a piedi con Google Maps"
    }

    private fun bindCommands(c: CommandsUi) {
        val wantOverflow = c.overflow.isNotEmpty()
        if (c.primary != primaryShown || wantOverflow != hasOverflowButton) {
            commandsRow.removeAllViews()
            buttons.clear()
            c.primary.forEach { command ->
                val b = newCommandButton(command)
                buttons[command] = b
                commandsRow.addView(b, buttonParams())
            }
            if (wantOverflow) {
                val more = HoldCommandButton(context).apply {
                    holdToConfirm = false
                    bind(R.drawable.ic_volvo_more, "Altro", "Altri comandi")
                    setOnClickListener { showMoreCommands() }
                }
                commandsRow.addView(more, buttonParams())
            }
            primaryShown = c.primary
            hasOverflowButton = wantOverflow
        }
        commandsRow.visibility = if (commandsRow.childCount == 0) View.GONE else View.VISIBLE
        val enabled = c.enabled && c.waitSeconds == 0
        for (i in 0 until commandsRow.childCount) {
            val b = commandsRow.getChildAt(i) as HoldCommandButton
            if (b.holdToConfirm) b.isEnabled = enabled || b.isBusy else b.isEnabled = c.enabled
        }
    }

    private fun buttonParams() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
        marginStart = dp(2)
        marginEnd = dp(2)
    }

    private fun newCommandButton(command: VolvoCommand, runtimeMinutes: () -> Int? = { null }): HoldCommandButton =
        HoldCommandButton(context).apply {
            bind(CommandLabels.icon(command), CommandLabels.label(command), CommandLabels.description(command))
            onShortTap = { showTransient("Tieni premuto per inviare «${CommandLabels.description(command)}»", 2_000L) }
            onConfirmed = { runCommand(command, runtimeMinutes(), this) }
        }

    private fun bindMessage(c: CommandsUi) {
        val now = System.currentTimeMillis()
        val unlock = unlockUntil?.takeIf { it > now }
        val text = when {
            transientMessage != null && now < transientUntil -> transientMessage
            c.waitSeconds > 0 -> "Limite di 10 comandi al minuto: attendi ${c.waitSeconds} s"
            unlock != null -> "Apri entro le ${Formats.time(unlock, java.time.ZoneId.systemDefault())}"
            c.climateText != null -> c.climateText
            else -> null
        }
        message.text = text.orEmpty()
        message.visibility = if (text == null) View.GONE else View.VISIBLE

        // Nuovo disegno quando scade qualcosa (messaggio, conto alla rovescia, «Apri entro»).
        val next = listOfNotNull(
            transientUntil.takeIf { it > now }?.minus(now),
            if (c.waitSeconds > 0) 1_000L else null,
            unlock?.minus(now),
        ).minOrNull()
        if (next != null && module != null) postDelayed(rerender, next.coerceAtLeast(250L))
    }

    // --- altezza disponibile ---

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }
        val available = MeasureSpec.getSize(heightMeasureSpec)
        if (available != lastAvailableHeight) {
            lastAvailableHeight = available
            extraHidden = 0
        }
        val availableDp = available / resources.displayMetrics.density
        hideImageForHeight = availableDp < IMAGE_MIN_HEIGHT_DP
        hideDetailsForHeight = availableDp < DETAILS_MIN_HEIGHT_DP
        applyHeightRules()

        // Se non basta ancora, si tolgono altre parti finché i pulsanti stanno interi.
        if (ui?.mode == CardMode.CONTENT) {
            val natural = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            super.onMeasure(widthMeasureSpec, natural)
            while (measuredHeight > available && extraHidden < MAX_EXTRA_HIDDEN) {
                extraHidden++
                applyHeightRules()
                super.onMeasure(widthMeasureSpec, natural)
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /**
     * Sotto 520dp niente immagine, sotto 420dp niente riga dei dettagli. Se serve ancora spazio:
     * immagine, dettagli, posizione e infine la riga degli stati ([extraHidden]).
     */
    private fun applyHeightRules() {
        val u = ui
        val content = u?.mode == CardMode.CONTENT
        val showImage = bitmap != null && !hideImageForHeight && extraHidden < 1
        setVisibility(imageBox, showImage)
        setVisibility(skeletonImage, !hideImageForHeight)
        setVisibility(headerLock, content && !showImage && u?.locked != null)
        setVisibility(details, !hideDetailsForHeight && extraHidden < 2 && !u?.detailsText.isNullOrEmpty())
        setVisibility(locationBox, u?.location != null && extraHidden < 3)
        val showStatuses = !u?.statuses.isNullOrEmpty() && extraHidden < 4
        setVisibility(statusRow, showStatuses)
        setVisibility(statusDivider, showStatuses)
    }

    private fun setVisibility(v: View, visible: Boolean) {
        val target = if (visible) View.VISIBLE else View.GONE
        if (v.visibility != target) v.visibility = target
    }

    // --- tocchi ---

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            // La pressione lunga apre il menu solo sulle aree vuote, non sui pulsanti.
            gestures.setIsLongpressEnabled(!hitsInteractive(this, ev.rawX.toInt(), ev.rawY.toInt()))
        }
        gestures.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    /** Le aree vuote del riquadro trattengono il tocco, così swipe e pressione lunga arrivano qui. */
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = true

    private val hitRect = Rect()
    private val location = IntArray(2)

    private fun hitsInteractive(view: View, rawX: Int, rawY: Int): Boolean {
        if (view.visibility != View.VISIBLE) return false
        if (view !== this && (view.isClickable || view.isLongClickable)) {
            view.getLocationOnScreen(location)
            hitRect.set(location[0], location[1], location[0] + view.width, location[1] + view.height)
            if (hitRect.contains(rawX, rawY)) return true
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                if (hitsInteractive(view.getChildAt(i), rawX, rawY)) return true
            }
        }
        return false
    }

    // --- azioni ---

    private fun manualRefresh() {
        val module = module ?: return
        if (!configComplete) {
            openSettings()
            return
        }
        if (module.auth.state.value !is AuthState.LoggedIn) {
            LoginFlow.start(activity)
            return
        }
        activity.lifecycleScope.launch { module.repository.refresh(RefreshTrigger.MANUAL) }
    }

    private fun onNoticeAction() {
        when (ui?.notice?.action) {
            NoticeAction.OPEN_SETTINGS -> openSettings()
            NoticeAction.LOGIN -> if (::activity.isInitialized) LoginFlow.start(activity)
            NoticeAction.REFRESH -> manualRefresh()
            else -> Unit
        }
    }

    private fun openSettings() {
        context.startActivity(Intent(context, VolvoSettingsActivity::class.java))
    }

    private fun showCardMenu() {
        if (module == null) return
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val loggedIn = module?.auth?.state?.value is AuthState.LoggedIn
        PopupMenu(context, header, Gravity.END).apply {
            menu.add(0, MENU_REFRESH, 0, "Aggiorna")
            menu.add(0, MENU_SETTINGS, 1, "Impostazioni Volvo")
            if (loggedIn) menu.add(0, MENU_LOGOUT, 2, "Esci")
            setOnMenuItemClickListener {
                when (it.itemId) {
                    MENU_REFRESH -> manualRefresh()
                    MENU_SETTINGS -> openSettings()
                    MENU_LOGOUT -> confirmLogout()
                }
                true
            }
            show()
        }
    }

    private fun confirmLogout() {
        AlertDialog.Builder(context)
            .setTitle("Uscire da Volvo ID?")
            .setMessage("I dati dell'auto salvati sul telefono vengono cancellati. La configurazione resta.")
            .setNegativeButton("Annulla", null)
            .setPositiveButton("Esci") { _, _ ->
                LoginFlow.logout(context)
                bitmap = null
                loadedImageUrl = null
                image.setImageDrawable(null)
                render()
            }
            .show()
    }

    private fun openNavigation(latitude: Double, longitude: Double) {
        val point = String.format(java.util.Locale.ROOT, "%.6f,%.6f", latitude, longitude)
        val maps = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$point&mode=w"))
            .setPackage("com.google.android.apps.maps")
        try {
            context.startActivity(maps)
        } catch (e: ActivityNotFoundException) {
            val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:$point?q=$point(${Uri.encode("La mia auto")})"))
            try {
                context.startActivity(geo)
            } catch (e2: ActivityNotFoundException) {
                Toast.makeText(context, "Nessuna app di mappe installata", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun runCommand(command: VolvoCommand, runtimeMinutes: Int?, button: HoldCommandButton) {
        val runner = runner ?: return
        runner.run(command, runtimeMinutes, object : CommandRunner.Listener {
            override fun onSending() {
                button.showSending()
            }

            override fun onResult(result: CommandResult) {
                val color = when (result.outcome) {
                    CommandOutcome.DONE -> colorOk
                    CommandOutcome.PENDING -> colorAccent
                    CommandOutcome.FAILED -> colorError
                }
                button.showResult(result.text, color)
                result.readyToUnlockUntilMillis?.let { unlockUntil = it }
                val full = listOfNotNull(
                    "${CommandLabels.description(command)}: ${result.text}",
                    result.detail?.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                showTransient(full, HoldCommandButton.RESULT_MILLIS)
            }

            override fun onCancelled(message: String?) {
                button.reset()
                if (message != null) showTransient(message, 4_000L)
            }
        })
    }

    private fun showTransient(text: String, millis: Long) {
        transientMessage = text
        transientUntil = System.currentTimeMillis() + millis
        if (module != null) render() else ui?.let { bindMessage(it.commands) }
    }

    // --- fogli ---

    private fun sheet(): BottomSheetDialog =
        BottomSheetDialog(context, com.google.android.material.R.style.Theme_MaterialComponents_Light_BottomSheetDialog)

    // Il foglio non ha un genitore a cui agganciarsi: lo gestisce BottomSheetDialog.
    @SuppressLint("InflateParams")
    private fun showStatusSheet(item: StatusItemUi) {
        val dialog = sheet()
        val view = LayoutInflater.from(dialog.context).inflate(R.layout.sheet_volvo_detail, null)
        view.findViewById<TextView>(R.id.sheet_title).text = item.detailTitle
        val list = view.findViewById<LinearLayout>(R.id.sheet_lines)
        item.detailLines.forEach { line ->
            list.addView(TextView(dialog.context).apply {
                text = line
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(color(R.color.volvo_text_primary))
                setPadding(0, dp(6), 0, dp(6))
            })
        }
        dialog.setContentView(view)
        dialog.show()
    }

    @SuppressLint("InflateParams")
    private fun showMoreCommands() {
        val c = ui?.commands ?: return
        val dialog = sheet()
        val view = LayoutInflater.from(dialog.context).inflate(R.layout.sheet_volvo_commands, null)
        val grid = view.findViewById<LinearLayout>(R.id.sheet_commands)
        val enabled = c.enabled && c.waitSeconds == 0

        val simple = c.overflow.filter { it != VolvoCommand.ENGINE_START }
        simple.chunked(3).forEach { rowCommands ->
            val row = LinearLayout(dialog.context).apply { orientation = LinearLayout.HORIZONTAL }
            rowCommands.forEach { command ->
                row.addView(newCommandButton(command).apply { isEnabled = enabled }, buttonParams())
            }
            repeat(3 - rowCommands.size) { row.addView(View(dialog.context), buttonParams()) }
            grid.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            })
        }

        val engineBox = view.findViewById<View>(R.id.sheet_engine)
        if (VolvoCommand.ENGINE_START in c.overflow) {
            engineBox.visibility = View.VISIBLE
            val minutes = view.findViewById<RadioGroup>(R.id.sheet_engine_minutes)
            val start = newCommandButton(VolvoCommand.ENGINE_START) {
                when (minutes.checkedRadioButtonId) {
                    R.id.sheet_engine_5 -> 5
                    R.id.sheet_engine_15 -> 15
                    else -> 10
                }
            }.apply { isEnabled = enabled }
            view.findViewById<ViewGroup>(R.id.sheet_engine_button).addView(
                start, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        } else {
            engineBox.visibility = View.GONE
        }

        dialog.setContentView(view)
        dialog.show()
    }

    // --- utilità ---

    private fun levelIcon(level: Level): Pair<Int, Int> = when (level) {
        Level.OK -> R.drawable.ic_volvo_ok to colorOk
        Level.WARN -> R.drawable.ic_volvo_warning to colorWarn
        Level.ERROR -> R.drawable.ic_volvo_error to colorError
        Level.UNKNOWN -> R.drawable.ic_volvo_unknown to colorUnknown
    }

    private fun color(res: Int) = ContextCompat.getColor(context, res)

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDetachedFromWindow() {
        removeCallbacks(rerender)
        super.onDetachedFromWindow()
    }

    companion object {
        const val IMAGE_MIN_HEIGHT_DP = 520f
        const val DETAILS_MIN_HEIGHT_DP = 420f
        private const val MAX_EXTRA_HIDDEN = 4
        private const val TICK_MILLIS = 30_000L
        private const val MENU_REFRESH = 1
        private const val MENU_SETTINGS = 2
        private const val MENU_LOGOUT = 3
    }
}
