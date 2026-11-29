package app.dinduy.frame

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreenViewProvider
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.dinduy.frame.editor.EditorScreen
import app.dinduy.frame.editor.EditorViewModel
import app.dinduy.frame.projects.OnboardingScreen
import app.dinduy.frame.projects.ProjectsScreen
import app.dinduy.frame.projects.ProjectsViewModel
import app.dinduy.frame.ui.DinduyFrameTheme
import app.dinduy.frame.ui.FrameMotion
import app.dinduy.frame.ui.LocalHapticsEnabled
import app.dinduy.frame.ui.ThemeMode

/** Single activity: splash, then onboarding (first launch), the project list, the editor and About. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        splash.setOnExitAnimationListener { provider -> animateSplashExit(provider) }
        val settings = (application as FrameApp).settings
        setContent {
            val s by settings.values.collectAsStateWithLifecycle()
            val mode = runCatching { ThemeMode.valueOf(s.themeMode) }.getOrDefault(ThemeMode.SYSTEM)
            CompositionLocalProvider(LocalHapticsEnabled provides s.haptics) {
                DinduyFrameTheme(mode = mode, dynamicColor = s.dynamicColor, leftHanded = s.leftHanded) {
                    AppRoot(s)
                }
            }
        }
    }

    /** The splash logo springs up and fades away instead of just disappearing. */
    private fun animateSplashExit(provider: SplashScreenViewProvider) {
        val icon: View = provider.iconView
        val root: View = provider.view
        SpringAnimation(icon, DynamicAnimation.SCALE_X, 1.25f).apply { spring.dampingRatio = SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY; spring.stiffness = SpringForce.STIFFNESS_LOW }.start()
        SpringAnimation(icon, DynamicAnimation.SCALE_Y, 1.25f).apply { spring.dampingRatio = SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY; spring.stiffness = SpringForce.STIFFNESS_LOW }.start()
        SpringAnimation(root, DynamicAnimation.ALPHA, 0f).apply {
            spring.dampingRatio = SpringForce.DAMPING_RATIO_NO_BOUNCY
            spring.stiffness = SpringForce.STIFFNESS_LOW
            addEndListener { _, _, _, _ -> provider.remove() }
        }.start()
    }
}

@Composable
private fun AppRoot(s: app.dinduy.frame.engine.SettingsValues) {
    val activity = androidx.compose.ui.platform.LocalContext.current as ComponentActivity
    val app = activity.application as FrameApp
    var route by rememberSaveable { mutableStateOf("home") }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(s.onboardingDone) {
        if (s.onboardingDone && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    val effective = if (!s.onboardingDone) "onboarding" else route
    AnimatedContent(
        effective,
        transitionSpec = { (fadeIn(FrameMotion.effects()) + scaleIn(FrameMotion.spatial(), initialScale = 0.94f)) togetherWith (fadeOut(FrameMotion.effects()) + scaleOut(FrameMotion.spatial(), targetScale = 1.04f)) },
        label = "route",
    ) { r ->
        when {
            r == "onboarding" -> OnboardingScreen(
                onFinish = { pro, left -> app.settings.update { it.copy(onboardingDone = true, proMode = pro, leftHanded = left) } },
                onSkip = { app.settings.update { it.copy(onboardingDone = true) } },
            )
            r == "about" -> AboutScreen(onBack = { route = "home" })
            r.startsWith("editor/") -> {
                val id = r.removePrefix("editor/")
                val vm: EditorViewModel = viewModel(
                    key = "editor-$id",
                    factory = viewModelFactory { initializer { EditorViewModel(app, createSavedStateHandle(), id, app.settings) } },
                )
                EditorScreen(vm, s, onExit = { route = "home" })
            }
            else -> {
                val vm: ProjectsViewModel = viewModel(factory = viewModelFactory { initializer { ProjectsViewModel(app, app.settings) } })
                LaunchedEffect(r) { vm.refresh() }
                ProjectsScreen(vm, s, onOpen = { route = "editor/$it" }, onAbout = { route = "about" })
            }
        }
    }
}
