package com.matteolobello.launcher.volvo.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import com.matteolobello.launcher.R
import com.matteolobello.launcher.volvo.VolvoModule
import com.matteolobello.launcher.volvo.api.VolvoCommand
import com.matteolobello.launcher.volvo.auth.AuthState
import com.matteolobello.launcher.volvo.data.RefreshTrigger
import com.matteolobello.launcher.volvo.ui.AuthKind
import com.matteolobello.launcher.volvo.ui.CardInput
import com.matteolobello.launcher.volvo.ui.NoticeAction
import com.matteolobello.launcher.volvo.ui.VolvoSettingsActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Widget per la home (anche quella di Paper Launcher dal Play Store). */
class VolvoWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        WidgetUpdater.requestUpdate(context, goAsync())
    }

    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        WidgetUpdater.requestUpdate(context, goAsync())
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_REFRESH) {
            WidgetUpdater.refreshFromWidget(context, goAsync())
            return
        }
        super.onReceive(context, intent)
    }

    companion object {
        const val ACTION_REFRESH = "it.diegoleva.paperlauncher.widget.REFRESH"
    }
}

/** Disegna tutti i widget quando cambiano dati, accesso, stile o colori. */
object WidgetUpdater {

    private const val RC_REFRESH = 1
    private const val RC_MAPS = 2
    private const val RC_ACCOUNT = 3
    private const val RC_MENU = 4
    private const val RC_COMMAND = 100

    /** Bitmap entro 12 MB (Android ammette 1,5 volte lo schermo). */
    private const val MAX_BITMAP_BYTES = 12_000_000f
    private const val DEFAULT_WIDTH_DP = 360
    private const val DEFAULT_HEIGHT_DP = 420

    private val mutex = Mutex()
    @Volatile private var attached = false

    /** Chiamato una volta da [VolvoModule.get]: ogni cambiamento dei dati ridisegna i widget. */
    @OptIn(FlowPreview::class)
    fun attach(context: Context, module: VolvoModule) {
        if (attached) return
        attached = true
        val app = context.applicationContext
        module.appScope.launch {
            combine(
                module.repository.snapshot,
                module.repository.refreshing,
                module.repository.lastOutcome,
                module.auth.state,
            ) { _, _, _, _ -> Unit }
                .debounce(400L)
                .collect { updateAll(app, module) }
        }
    }

    fun widgetIds(context: Context): IntArray =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, VolvoWidgetProvider::class.java))

    fun requestUpdate(context: Context, pending: BroadcastReceiver.PendingResult? = null) {
        val app = context.applicationContext
        val module = VolvoModule.get(app)
        module.appScope.launch {
            try {
                updateAll(app, module)
            } finally {
                pending?.finish()
            }
        }
    }

    /** Tocco sull'intestazione: aggiornamento manuale (il disegno segue i flow del repository). */
    fun refreshFromWidget(context: Context, pending: BroadcastReceiver.PendingResult) {
        val app = context.applicationContext
        val module = VolvoModule.get(app)
        module.appScope.launch {
            try {
                module.repository.loadCache()
                val job = module.appScope.async { module.repository.refresh(RefreshTrigger.MANUAL) }
                withTimeoutOrNull(8_000L) { job.await() }
            } finally {
                pending.finish()
            }
        }
    }

    suspend fun updateAll(context: Context, module: VolvoModule) {
        mutex.withLock {
            val manager = AppWidgetManager.getInstance(context)
            val ids = widgetIds(context)
            if (ids.isEmpty()) return
            val content = content(context, module)
            val appearance = WidgetAppearanceStore(module.prefs).load()
            val fonts = WidgetFonts.get(context)
            withContext(Dispatchers.Default) {
                ids.forEach { id ->
                    try {
                        manager.updateAppWidget(id, views(context, manager, id, content, appearance, fonts))
                    } catch (e: Exception) {
                        Log.w(VolvoModule.LOG_TAG, "Widget $id non aggiornato: ${e.javaClass.simpleName}")
                    }
                }
            }
            if (!fonts.complete) {
                module.appScope.launch {
                    if (WidgetFonts.downloadMissing(context)) updateAll(context, module)
                }
            }
        }
    }

    /** Contenuto con i dati veri (cache compresa) e l'indirizzo dal Geocoder. */
    suspend fun content(context: Context, module: VolvoModule): WidgetContent {
        module.repository.loadCache()
        val input = withContext(Dispatchers.IO) { currentInput(module) }
        val address = input.snapshot.location?.let { loc ->
            withTimeoutOrNull(4_000L) { module.addressResolver.resolve(loc.latitude, loc.longitude) }
        }
        return WidgetContentMapper.map(input, address)
    }

    fun currentInput(module: VolvoModule): CardInput {
        val repo = module.repository
        return CardInput(
            configComplete = module.configStore.load().isComplete,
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

    /** Misura del widget in dp secondo il launcher (in verticale: larghezza minima, altezza massima). */
    fun sizeDp(context: Context, manager: AppWidgetManager, id: Int): Pair<Int, Int> {
        val options = manager.getAppWidgetOptions(id)
        val portrait = context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        val w = options.getInt(if (portrait) AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)
        val h = options.getInt(if (portrait) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        return if (w > 40 && h > 40) w to h else DEFAULT_WIDTH_DP to DEFAULT_HEIGHT_DP
    }

    /** Pixel per dp della bitmap: la densità dello schermo, ridotta solo per restare entro il limite. */
    fun bitmapDensity(context: Context, widthDp: Int, heightDp: Int): Float {
        val density = context.resources.displayMetrics.density
        val bytes = widthDp * density * heightDp * density * 4f
        return if (bytes > MAX_BITMAP_BYTES) density * sqrt(MAX_BITMAP_BYTES / bytes) else density
    }

    private fun views(
        context: Context,
        manager: AppWidgetManager,
        id: Int,
        content: WidgetContent,
        appearance: WidgetAppearance,
        fonts: WidgetFonts.Faces,
    ): RemoteViews {
        val (wDp, hDp) = sizeDp(context, manager, id)
        val px = bitmapDensity(context, wDp, hDp)
        val render = WidgetRenderer(fonts).render(content, appearance, (wDp * px).roundToInt(), (hDp * px).roundToInt(), px)
        val views = RemoteViews(context.packageName, R.layout.widget_volvo)
        views.setImageViewBitmap(R.id.widget_image, render.bitmap)
        views.setContentDescription(R.id.widget_image, content.accessibilitySummary)
        views.setInt(R.id.widget_root, "setBackgroundColor", appearance.palette.background)
        bindHits(context, views, content, render, px)
        return views
    }

    private val CELL_IDS = intArrayOf(R.id.hit_cmd_0, R.id.hit_cmd_1, R.id.hit_cmd_2, R.id.hit_cmd_3, R.id.hit_cmd_4)

    private fun bindHits(context: Context, views: RemoteViews, content: WidgetContent, render: WidgetRender, px: Float) {
        val notice = content.notice
        val rootIntent = if (notice != null) noticeIntent(context, notice.action) else menuIntent(context)
        views.setOnClickPendingIntent(R.id.widget_root, rootIntent)
        // Prima di Android 12 le zone non si possono misurare: un tocco apre il menu dei comandi.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || render.hits.whole || notice != null) {
            views.setViewVisibility(R.id.widget_hits, View.GONE)
        } else {
            bindZones(context, views, content, render, px)
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun bindZones(context: Context, views: RemoteViews, content: WidgetContent, render: WidgetRender, px: Float) {
        val hits = render.hits
        views.setViewVisibility(R.id.widget_hits, View.VISIBLE)
        val w = render.bitmap.width.toFloat()
        val h = render.bitmap.height.toFloat()
        fun dp(value: Float) = max(0f, value) / px

        val header = hits.header
        val commands = hits.commands.take(CELL_IDS.size)
        val headerTop = header?.top ?: 0f
        val headerBottom = header?.bottom ?: headerTop
        val cmdTop = commands.minOfOrNull { it.top } ?: h
        val cmdBottom = commands.maxOfOrNull { it.bottom } ?: h
        val location = hits.location?.takeIf { it.top >= headerBottom && it.bottom <= cmdTop }
        val locTop = location?.top ?: cmdTop
        val locBottom = location?.bottom ?: cmdTop

        val dip = TypedValue.COMPLEX_UNIT_DIP
        views.setViewLayoutHeight(R.id.hit_top, dp(headerTop), dip)
        views.setViewLayoutHeight(R.id.hit_header, dp(headerBottom - headerTop), dip)
        views.setViewLayoutHeight(R.id.hit_location, dp(locBottom - locTop), dip)
        views.setViewLayoutHeight(R.id.hit_mid, dp(cmdTop - locBottom), dip)
        views.setViewLayoutHeight(R.id.hit_commands, dp(cmdBottom - cmdTop), dip)
        views.setViewLayoutHeight(R.id.hit_bottom, dp(h - cmdBottom), dip)

        val menu = menuIntent(context)
        listOf(R.id.hit_top, R.id.hit_body, R.id.hit_mid, R.id.hit_bottom).forEach {
            views.setOnClickPendingIntent(it, menu)
        }
        views.setContentDescription(R.id.hit_body, "Comandi Volvo")

        views.setOnClickPendingIntent(R.id.hit_header, refreshIntent(context))
        views.setContentDescription(R.id.hit_header, "Aggiorna i dati Volvo")

        if (location != null && content.location != null) {
            views.setOnClickPendingIntent(R.id.hit_location, mapsIntent(context, content.location))
            views.setContentDescription(R.id.hit_location, "Portami all'auto: ${content.location.title.lowercase(Locale.ITALIAN)}")
        }

        if (commands.isNotEmpty()) {
            views.setViewLayoutWidth(R.id.hit_cmd_left, dp(commands.first().left), dip)
            views.setViewLayoutWidth(R.id.hit_cmd_right, dp(w - commands.last().right), dip)
        }
        CELL_IDS.forEachIndexed { i, cellId ->
            val cmd = content.commands.getOrNull(i)
            if (cmd == null || i >= commands.size) {
                views.setViewVisibility(cellId, View.GONE)
            } else {
                views.setViewVisibility(cellId, View.VISIBLE)
                views.setOnClickPendingIntent(cellId, commandIntent(context, cmd.command))
                views.setContentDescription(cellId, cmd.description)
            }
        }
    }

    private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    fun refreshIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, RC_REFRESH,
        Intent(context, VolvoWidgetProvider::class.java).setAction(VolvoWidgetProvider.ACTION_REFRESH),
        FLAGS,
    )

    private fun commandIntent(context: Context, command: VolvoCommand?): PendingIntent =
        PendingIntent.getActivity(context, RC_COMMAND + (command?.ordinal ?: 50), VolvoWidgetActionActivity.intent(context, command), FLAGS)

    private fun menuIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(context, RC_MENU, VolvoWidgetActionActivity.intent(context, null), FLAGS)

    private fun mapsIntent(context: Context, location: WidgetLocation): PendingIntent {
        val point = String.format(Locale.ROOT, "%.6f,%.6f", location.latitude, location.longitude)
        val maps = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$point&mode=w"))
            .setPackage("com.google.android.apps.maps")
        val intent = if (maps.resolveActivity(context.packageManager) != null) maps
        else Intent(Intent.ACTION_VIEW, Uri.parse("geo:$point?q=$point(${Uri.encode("La mia auto")})"))
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(context, RC_MAPS, intent, FLAGS)
    }

    /** Impostazioni dell'account sopra la schermata del widget (Indietro torna lì, non alla home del fork). */
    fun accountIntent(context: Context): PendingIntent = PendingIntent.getActivities(
        context, RC_ACCOUNT,
        arrayOf(
            VolvoWidgetSettingsActivity.intent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            Intent(context, VolvoSettingsActivity::class.java),
        ),
        FLAGS,
    )

    private fun noticeIntent(context: Context, action: NoticeAction): PendingIntent = when (action) {
        NoticeAction.REFRESH -> refreshIntent(context)
        NoticeAction.OPEN_SETTINGS, NoticeAction.LOGIN -> accountIntent(context)
        NoticeAction.NONE -> menuIntent(context)
    }
}
