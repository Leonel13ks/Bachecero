package com.example.bachecero.ui.splash

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.app.ActivityOptions
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import com.example.bachecero.MainActivity
import com.example.bachecero.R
import com.example.bachecero.databinding.ActivitySplashBinding
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Pantalla de inicio: el ícono aparece, el pin "cae" sobre el bache con un golpe
 * y una campanita, y luego entra el nombre de la app. Tocar la pantalla la omite.
 */
class SplashActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySplashBinding
    private var reproductor: MediaPlayer? = null
    private var animacion: AnimatorSet? = null
    private var navegando = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivitySplashBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prepararEstadoInicial()
        binding.raiz.setOnClickListener { irAMain() }
        // Esperamos al primer layout para conocer la altura real de la pantalla.
        binding.raiz.post { iniciarAnimacion() }

        lifecycleScope.launch {
            delay(DURACION_TOTAL_MS)
            lifecycle.withStarted { irAMain() }
        }
    }

    private fun prepararEstadoInicial() = with(binding) {
        icono.alpha = 0f
        icono.scaleX = 0.6f
        icono.scaleY = 0.6f
        pin.alpha = 0f
        sombra.alpha = 0f
        sombra.scaleX = 0.2f
        titulo.alpha = 0f
        lema.alpha = 0f
        omitir.alpha = 0f
    }

    private fun iniciarAnimacion() = with(binding) {
        val dp = resources.displayMetrics.density
        // El pin empieza por encima del borde superior de la pantalla.
        val ubicacion = IntArray(2).also { pin.getLocationInWindow(it) }
        val inicioPin = -(ubicacion[1] + pin.height).toFloat()
        pin.translationY = inicioPin
        // Pivote en la punta del pin (≈ 62 % de la altura del viewport 108) para el "aplastado".
        pin.pivotY = pin.height * 0.62f

        // 1) Aparece el ícono.
        val entradaIcono = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(icono, View.ALPHA, 0f, 1f),
                ObjectAnimator.ofFloat(icono, View.SCALE_X, 0.6f, 1f),
                ObjectAnimator.ofFloat(icono, View.SCALE_Y, 0.6f, 1f),
            )
            duration = 350
            interpolator = OvershootInterpolator(1.6f)
        }

        // 2) Cae el pin mientras su sombra crece; el sonido arranca aquí.
        val caida = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(pin, View.TRANSLATION_Y, inicioPin, 0f),
                ObjectAnimator.ofFloat(sombra, View.ALPHA, 0f, 1f),
                ObjectAnimator.ofFloat(sombra, View.SCALE_X, 0.2f, 1f),
            )
            duration = CAIDA_MS
            interpolator = AccelerateInterpolator(1.8f)
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationStart(animation: Animator) {
                    pin.alpha = 1f
                    reproducirSonido()
                }
            })
        }

        // 3) Impacto: el pin se aplasta y rebota, el ícono se sacude.
        val impacto = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(pin, View.SCALE_Y, 1f, 0.78f, 1.08f, 1f),
                ObjectAnimator.ofFloat(pin, View.SCALE_X, 1f, 1.15f, 0.96f, 1f),
                ObjectAnimator.ofFloat(icono, View.TRANSLATION_Y, 0f, 6 * dp, -2 * dp, 0f),
                ObjectAnimator.ofFloat(icono, View.ROTATION, 0f, -2.5f, 1.5f, 0f),
            )
            duration = 380
            interpolator = DecelerateInterpolator()
        }

        // 4) Entra el texto.
        val textos = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(titulo, View.ALPHA, 0f, 1f),
                ObjectAnimator.ofFloat(titulo, View.TRANSLATION_Y, 24 * dp, 0f),
                ObjectAnimator.ofFloat(lema, View.ALPHA, 0f, 1f).setDuration(600),
                ObjectAnimator.ofFloat(lema, View.TRANSLATION_Y, 24 * dp, 0f).setDuration(600),
                ObjectAnimator.ofFloat(omitir, View.ALPHA, 0f, 0.6f).setDuration(800),
            )
            duration = 450
            interpolator = DecelerateInterpolator(1.5f)
        }

        animacion = AnimatorSet().apply {
            playSequentially(entradaIcono, caida, impacto)
            play(textos).after(impacto)
            start()
        }
    }

    /** Reproduce el sonido solo si el teléfono no está en silencio o vibración. */
    private fun reproducirSonido() {
        val audio = getSystemService(AudioManager::class.java) ?: return
        if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val atributos = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        reproductor = MediaPlayer.create(this, R.raw.splash_sonido, atributos, audio.generateAudioSessionId())
            ?.apply {
                setOnCompletionListener { liberarSonido() }
                start()
            }
    }

    private fun liberarSonido() {
        reproductor?.release()
        reproductor = null
    }

    private fun irAMain() {
        if (navegando || isFinishing) return
        navegando = true
        val opciones = ActivityOptions.makeCustomAnimation(
            this, android.R.anim.fade_in, android.R.anim.fade_out
        )
        startActivity(Intent(this, MainActivity::class.java), opciones.toBundle())
        finish()
    }

    override fun onStop() {
        super.onStop()
        // Si el usuario sale durante la animación, que no siga sonando.
        liberarSonido()
    }

    override fun onDestroy() {
        animacion?.cancel()
        liberarSonido()
        super.onDestroy()
    }

    private companion object {
        const val CAIDA_MS = 450L
        const val DURACION_TOTAL_MS = 2600L
    }
}
