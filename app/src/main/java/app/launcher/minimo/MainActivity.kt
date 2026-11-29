package app.launcher.minimo

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class AppItem(
    val id: String,
    val label: String,
    val component: ComponentName,
    val icon: ImageBitmap,
) {
    val entry = Entry(id, label)
}

class MainActivity : ComponentActivity() {
    private val pkgVersion = mutableIntStateOf(0)
    private val homeSignal = mutableIntStateOf(0)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            pkgVersion.intValue++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_EXPORTED)

        setContent { LauncherScreen(pkgVersion.intValue, homeSignal.intValue) }
    }

    // Botão Home apertado de novo: volta ao estado inicial
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        homeSignal.intValue++
    }

    override fun onDestroy() {
        unregisterReceiver(receiver)
        super.onDestroy()
    }
}

private fun loadApps(ctx: Context): List<AppItem> {
    val pm = ctx.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(intent, 0)
        .filter { it.activityInfo.packageName != ctx.packageName }
        .map { ri ->
            val ai = ri.activityInfo
            val cn = ComponentName(ai.packageName, ai.name)
            AppItem(
                id = cn.flattenToString(),
                label = ri.loadLabel(pm).toString(),
                component = cn,
                icon = ri.loadIcon(pm).toBitmap(96, 96).asImageBitmap(),
            )
        }
        .sortedBy { it.entry.norm }
}

private val textShadow = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 2f), 10f)

private fun style(size: Int, weight: FontWeight = FontWeight.Normal, alpha: Float = 1f) =
    TextStyle(
        color = Color.White.copy(alpha = alpha),
        fontSize = size.sp,
        fontWeight = weight,
        shadow = textShadow,
    )

@Composable
fun LauncherScreen(pkgVersion: Int, homeSignal: Int) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE) }

    var apps by remember { mutableStateOf(emptyList<AppItem>()) }
    LaunchedEffect(pkgVersion) {
        apps = withContext(Dispatchers.Default) { loadApps(ctx) }
    }

    var recentIds by remember {
        mutableStateOf(prefs.getString("recents", "")!!.split(",").filter { it.isNotEmpty() })
    }
    var query by remember { mutableStateOf("") }
    var cancelledFor by remember { mutableStateOf<String?>(null) }
    var drawer by remember { mutableStateOf(false) }

    fun launch(app: AppItem) {
        recentIds = (listOf(app.id) + recentIds.filter { it != app.id }).take(20)
        prefs.edit().putString("recents", recentIds.joinToString(",")).apply()
        ctx.startActivity(
            Intent.makeMainActivity(app.component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        )
    }

    // Home apertado: fecha gaveta e limpa busca
    LaunchedEffect(homeSignal) {
        drawer = false
        query = ""
    }

    // Relógio: atualiza uma vez por minuto
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalDateTime.now()
            delay((60 - now.second) * 1000L - now.nano / 1_000_000)
        }
    }
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val dateFmt = remember { DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM", Locale("pt", "BR")) }

    // Busca com convergência
    val byId = remember(apps) { apps.associateBy { it.id } }
    val ranked = remember(query, apps, recentIds) {
        search(apps.map { it.entry }, query, recentIds)
    }
    val converged = isConverged(ranked, query) && cancelledFor != query
    val leader = if (converged) byId[ranked.first().entry.id] else null

    // Abre sozinho após 0,9s; digitar mais ou tocar no aviso cancela
    LaunchedEffect(query, converged) {
        if (converged) {
            delay(900)
            byId[ranked.first().entry.id]?.let { launch(it) }
            query = ""
        }
    }

    // Blur do papel de parede atrás da gaveta (Android 12+)
    LaunchedEffect(drawer) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (ctx as? Activity)?.window?.let { w ->
                w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                val lp = w.attributes
                lp.blurBehindRadius = if (drawer) 60 else 0
                w.attributes = lp
            }
        }
    }

    BackHandler(enabled = drawer || query.isNotEmpty()) {
        if (drawer) drawer = false else query = ""
    }

    val recents = remember(recentIds, byId) { recentIds.mapNotNull { byId[it] }.take(6) }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                var total = 0f
                detectVerticalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = { if (total < -150f && query.isEmpty()) drawer = true },
                    onVerticalDrag = { _, dy -> total += dy },
                )
            }
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
                .padding(horizontal = 28.dp)
        ) {
            Column(Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Spacer(Modifier.height(56.dp))
                    BasicText(now.format(timeFmt), style = style(76, FontWeight.Light))
                    BasicText(
                        now.format(dateFmt).replaceFirstChar { it.uppercase() },
                        style = style(16, alpha = 0.85f),
                    )
                    Spacer(Modifier.height(40.dp))
                    recents.forEach { app -> AppRow(app) { launch(app) } }
                } else {
                    if (leader != null) {
                        BasicText(
                            "Abrindo ${leader.label}… toque para cancelar",
                            style = style(14, alpha = 0.9f),
                            modifier = Modifier
                                .padding(vertical = 12.dp)
                                .clickable { cancelledFor = query },
                        )
                    }
                    LazyColumn(reverseLayout = false) {
                        items(ranked, key = { it.entry.id }) { r ->
                            byId[r.entry.id]?.let { app ->
                                AppRow(app) { launch(app); query = "" }
                            }
                        }
                    }
                }
            }

            BasicTextField(
                value = query,
                onValueChange = { query = it; cancelledFor = null },
                singleLine = true,
                textStyle = style(20),
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    ranked.firstOrNull()?.let { r ->
                        byId[r.entry.id]?.let { launch(it); query = "" }
                    }
                }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 20.dp),
                decorationBox = { inner ->
                    Box {
                        if (query.isEmpty()) {
                            BasicText("Digite para buscar", style = style(20, alpha = 0.55f))
                        }
                        inner()
                    }
                },
            )
        }

        // Gaveta de apps (deslize para cima na home)
        AnimatedVisibility(
            visible = drawer,
            enter = slideInVertically { it / 3 } + fadeIn(),
            exit = slideOutVertically { it / 3 } + fadeOut(),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (Build.VERSION.SDK_INT >= 31) 0.35f else 0.65f))
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .systemBarsPadding()
                        .padding(horizontal = 28.dp),
                    contentPadding = PaddingValues(vertical = 16.dp),
                ) {
                    items(apps, key = { it.id }) { app ->
                        AppRow(app) { drawer = false; launch(app) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppRow(app: AppItem, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            bitmap = app.icon,
            contentDescription = null,
            modifier = Modifier.size(36.dp).alpha(0.95f),
        )
        Spacer(Modifier.width(16.dp))
        BasicText(app.label, style = style(18))
    }
}
