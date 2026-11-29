package com.eric.todo.alarm

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eric.todo.data.TaskStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The alarm page: fills the screen (also over the lock screen), keeps the screen on,
 * ignores the Back button. Done and Stop need a press-and-hold so a bump can't dismiss it.
 */
class AlarmActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_ID = "task_id"
        fun intent(context: Context, id: String): Intent =
            Intent(context, AlarmActivity::class.java)
                .putExtra(EXTRA_ID, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Back does nothing: answer the alarm with the buttons.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = Unit
        })
        TaskStore.init(this)
        val startId = intent.getStringExtra(EXTRA_ID)

        setContent {
            val ringingId by AlarmService.ringing.collectAsStateWithLifecycle()
            val id = ringingId ?: startId
            // Alarm answered (here, from the notification, or on another device): close the page.
            LaunchedEffect(ringingId) {
                if (ringingId == null) { delay(800); if (AlarmService.ringing.value == null) finish() }
            }
            if (id != null) AlarmPage(
                id = id,
                onAction = { action, minutes ->
                    startService(AlarmService.intent(this, action, id, minutes))
                    finish()
                },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

}

@Composable
private fun AlarmPage(id: String, onAction: (String, Int) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val tasks by TaskStore.tasks.collectAsStateWithLifecycle()
    val task = tasks.firstOrNull { it.id == id }
    val text = if (id == AlarmScheduler.TEST_ID) AlarmService.textFor(context, id) else task?.text ?: AlarmService.textFor(context, id)

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }

    // Pulsing background so it can't be mistaken for anything else.
    val pulse = rememberInfiniteTransition(label = "pulse")
    val bg by pulse.animateColor(
        initialValue = Color(0xFFB3261E), targetValue = Color(0xFFE8833A),
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "bg",
    )

    Box(Modifier.fillMaxSize().background(bg)) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("⏰  TASK ALARM", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(now)),
                color = Color.White, fontSize = 64.sp, fontWeight = FontWeight.Black,
            )
            if (task != null) {
                Box(Modifier.background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 4.dp)) {
                    Text(task.list.uppercase() + if (task.urgent) "  ·  URGENT" else "", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(16.dp))
            // The task itself, as big as fits.
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Color.White, RoundedCornerShape(24.dp))
                    .padding(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text,
                        color = Color.Black,
                        fontSize = if (text.length > 80) 30.sp else 40.sp,
                        lineHeight = if (text.length > 80) 36.sp else 48.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            HoldButton("HOLD  ·  DONE ✓", Color(0xFF1B8A4B), height = 84) { onAction(AlarmService.ACTION_DONE, 0) }
            Spacer(Modifier.height(12.dp))
            Text("Snooze", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(5 to "5 min", 10 to "10 min", 30 to "30 min", 60 to "1 hour").forEach { (m, label) ->
                    Box(
                        Modifier
                            .weight(1f)
                            .height(64.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.35f))
                            .border(2.dp, Color.White, RoundedCornerShape(16.dp))
                            .clickable { onAction(AlarmService.ACTION_SNOOZE, m) },
                        contentAlignment = Alignment.Center,
                    ) { Text(label, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                }
            }
            Spacer(Modifier.height(12.dp))
            HoldButton("HOLD  ·  STOP ALARM (keep task)", Color.Black.copy(alpha = 0.45f), height = 60, fontSize = 17) {
                onAction(AlarmService.ACTION_STOP, 0)
            }
        }
    }
}

/** Fills up while you hold it; fires only after a full 1.2 seconds. */
@Composable
private fun HoldButton(label: String, color: Color, height: Int, fontSize: Int = 22, onHeld: () -> Unit) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(
        Modifier
            .fillMaxWidth()
            .height(height.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(color)
            .border(3.dp, Color.White, RoundedCornerShape(20.dp))
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    val job = scope.launch {
                        progress.snapTo(0f)
                        progress.animateTo(1f, tween(1200, easing = LinearEasing))
                        onHeld()
                    }
                    tryAwaitRelease()
                    if (progress.value < 1f) {
                        job.cancel()
                        scope.launch { progress.animateTo(0f, tween(200)) }
                    }
                })
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.value).background(Color.White.copy(alpha = 0.35f)))
        Text(label, color = Color.White, fontSize = fontSize.sp, fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}
