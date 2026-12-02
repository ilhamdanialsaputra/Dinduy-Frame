package app.dinduy.frame.ui

import androidx.annotation.RawRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition

/** Animasi Lottie bawaan aplikasi (file JSON di res/raw). */
object LottieRes {
    val Empty: Int get() = R.raw.lottie_empty
    val Success: Int get() = R.raw.lottie_success
}

/**
 * Animasi Lottie untuk ilustrasi (empty state, sukses export, dst). [iterations] = [LottieConstants.IterateForever]
 * untuk berulang, atau 1 untuk sekali putar.
 */
@Composable
fun LottieHero(@RawRes res: Int, modifier: Modifier = Modifier, iterations: Int = LottieConstants.IterateForever) {
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(res))
    LottieAnimation(composition = composition, iterations = iterations, modifier = modifier)
}
