package com.limelight.binding.input

import android.media.AudioAttributes
import android.os.Build
import android.os.CombinedVibration
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.annotation.RequiresApi
import kotlin.math.max
import kotlin.math.min

private const val RUMBLE_DURATION_MS = 60000L
private const val QUAD_VIBRATOR_COUNT = 4
private const val PERCENT = 100
private const val UNSIGNED_SHORT_MASK = 0xFFFF

@RequiresApi(Build.VERSION_CODES.S)
internal fun hasDualAmplitudeControlledRumbleVibrators(vm: VibratorManager): Boolean {
    val vibratorIds = vm.vibratorIds

    // There must be exactly 2 vibrators on this device
    if (vibratorIds.size != 2) {
        return false
    }

    // Both vibrators must have amplitude control
    for (vid in vibratorIds) {
        if (!vm.getVibrator(vid).hasAmplitudeControl()) {
            return false
        }
    }

    return true
}

// The amplitude (0-255) for a motor value: its high byte, but never 0 for a motor that is not
// zero, so a weak rumble is not lost and only a real zero cancels the vibration.
private fun motorAmplitude(motor: Short): Int {
    if (motor.toInt() == 0) {
        return 0
    }
    val highByte = (motor.toInt() shr 8) and 0xFF
    return highByte.coerceAtLeast(1)
}

// This must only be called if hasDualAmplitudeControlledRumbleVibrators() is true!
@RequiresApi(Build.VERSION_CODES.S)
internal fun rumbleDualVibrators(
    vm: VibratorManager,
    lowFreqMotor: Short,
    highFreqMotor: Short,
) {
    // Normalize motor values to 0-255 amplitudes for VibrationManager
    val highFreqAmplitude = motorAmplitude(highFreqMotor)
    val lowFreqAmplitude = motorAmplitude(lowFreqMotor)

    // If they're both zero, we can just call cancel().
    if (lowFreqAmplitude == 0 && highFreqAmplitude == 0) {
        vm.cancel()
        return
    }

    // There's no documentation that states that vibrators for FF_RUMBLE input devices will
    // always be enumerated in this order, but it seems consistent between Xbox Series X (USB),
    // PS3 (USB), and PS4 (USB+BT) controllers on Android 12 Beta 3.
    val vibratorIds = vm.vibratorIds
    val vibratorAmplitudes = intArrayOf(highFreqAmplitude, lowFreqAmplitude)

    val combo = CombinedVibration.startParallel()

    for (i in vibratorIds.indices) {
        // It's illegal to create a VibrationEffect with an amplitude of 0.
        // Simply excluding that vibrator from our ParallelCombination will turn it off.
        if (vibratorAmplitudes[i] != 0) {
            combo.addVibrator(
                vibratorIds[i],
                VibrationEffect.createOneShot(RUMBLE_DURATION_MS, vibratorAmplitudes[i]),
            )
        }
    }

    val vibrationAttributes = VibrationAttributes.Builder()

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        vibrationAttributes.setUsage(VibrationAttributes.USAGE_MEDIA)
    }

    vm.vibrate(combo.combine(), vibrationAttributes.build())
}

@RequiresApi(Build.VERSION_CODES.S)
internal fun hasQuadAmplitudeControlledRumbleVibrators(vm: VibratorManager): Boolean {
    val vibratorIds = vm.vibratorIds

    // There must be exactly 4 vibrators on this device
    if (vibratorIds.size != QUAD_VIBRATOR_COUNT) {
        return false
    }

    // All vibrators must have amplitude control
    for (vid in vibratorIds) {
        if (!vm.getVibrator(vid).hasAmplitudeControl()) {
            return false
        }
    }

    return true
}

// This must only be called if hasQuadAmplitudeControlledRumbleVibrators() is true!
@RequiresApi(Build.VERSION_CODES.S)
internal fun rumbleQuadVibrators(
    vm: VibratorManager,
    lowFreqMotor: Short,
    highFreqMotor: Short,
    leftTrigger: Short,
    rightTrigger: Short,
) {
    // Normalize motor values to 0-255 amplitudes for VibrationManager
    val highFreqAmplitude = motorAmplitude(highFreqMotor)
    val lowFreqAmplitude = motorAmplitude(lowFreqMotor)
    val leftTriggerAmplitude = motorAmplitude(leftTrigger)
    val rightTriggerAmplitude = motorAmplitude(rightTrigger)

    // If they're all zero, we can just call cancel().
    val motorsOff = lowFreqAmplitude == 0 && highFreqAmplitude == 0
    val triggersOff = leftTriggerAmplitude == 0 && rightTriggerAmplitude == 0
    if (motorsOff && triggersOff) {
        vm.cancel()
        return
    }

    // This is a guess based upon the behavior of FF_RUMBLE, but untested due to lack of Linux
    // support for trigger rumble!
    val vibratorIds = vm.vibratorIds
    val vibratorAmplitudes =
        intArrayOf(
            highFreqAmplitude,
            lowFreqAmplitude,
            leftTriggerAmplitude,
            rightTriggerAmplitude,
        )

    val combo = CombinedVibration.startParallel()

    for (i in vibratorIds.indices) {
        // It's illegal to create a VibrationEffect with an amplitude of 0.
        // Simply excluding that vibrator from our ParallelCombination will turn it off.
        if (vibratorAmplitudes[i] != 0) {
            combo.addVibrator(
                vibratorIds[i],
                VibrationEffect.createOneShot(RUMBLE_DURATION_MS, vibratorAmplitudes[i]),
            )
        }
    }

    val vibrationAttributes = VibrationAttributes.Builder()

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        vibrationAttributes.setUsage(VibrationAttributes.USAGE_MEDIA)
    }

    vm.vibrate(combo.combine(), vibrationAttributes.build())
}

// We cast the unsigned short value to a signed int before multiplying by the preferred
// strength. The resulting value is capped at 65534 before we cast it back to a short so it
// doesn't go above 100%. A motor that is not zero stays at 1 at least, so a weak rumble is not
// scaled to nothing and cancelled; a strength of 0 still turns the vibration off.
internal fun scaledFallbackMotor(motor: Short, strength: Int): Short {
    val unsigned = motor.toInt() and UNSIGNED_SHORT_MASK
    val scaled = min((unsigned * strength) / PERCENT, Short.MAX_VALUE * 2)
    return if (unsigned != 0 && strength > 0) max(1, scaled).toShort() else scaled.toShort()
}

internal fun rumbleSingleVibrator(
    vibrator: Vibrator,
    lowFreqMotor: Short,
    highFreqMotor: Short,
) {
    // Since we can only use a single amplitude value, compute the desired amplitude
    // by taking 80% of the big motor and 33% of the small motor, then capping to 255.
    // NB: This value is now 0-255 as required by VibrationEffect.
    val lowFreqMotorMSB = (lowFreqMotor.toInt() shr 8) and 0xFF
    val highFreqMotorMSB = (highFreqMotor.toInt() shr 8) and 0xFF
    val weightedAmplitude = min(255, ((lowFreqMotorMSB * 0.80) + (highFreqMotorMSB * 0.33)).toInt())

    // The weighted amplitude can be 0 even though the inputs are not (ex: lowFreqMotor == 0 &&
    // highFreqMotor == 1). A motor that is not zero never drops to nothing: only a real zero
    // cancels.
    val simulatedAmplitude =
        if (lowFreqMotor.toInt() == 0 && highFreqMotor.toInt() == 0) {
            0
        } else {
            max(1, weightedAmplitude)
        }

    if (simulatedAmplitude == 0) {
        // This case is easy - just cancel the current effect and get out.
        vibrator.cancel()
        return
    }

    // Attempt to use amplitude-based control if we're on Oreo and the device
    // supports amplitude-based vibration control.
    if (vibrator.hasAmplitudeControl()) {
        val effect = VibrationEffect.createOneShot(RUMBLE_DURATION_MS, simulatedAmplitude)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val vibrationAttributes =
                VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_MEDIA).build()
            vibrator.vibrate(effect, vibrationAttributes)
        } else {
            val audioAttributes =
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build()
            // Kept (BORE-181): below Android 13 vibrate takes no VibrationAttributes.
            @Suppress("DEPRECATION") vibrator.vibrate(effect, audioAttributes)
        }
        return
    }

    // If we reach this point, we don't have amplitude controls available, so
    // we must emulate it by PWMing the vibration. Ick.
    val pwmPeriod = 20L
    val onTime = ((simulatedAmplitude / 255.0) * pwmPeriod).toLong()
    val offTime = pwmPeriod - onTime
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val vibrationAttributes =
            VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_MEDIA).build()
        vibrator.vibrate(
            VibrationEffect.createWaveform(longArrayOf(0, onTime, offTime), 0),
            vibrationAttributes,
        )
    } else {
        val audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build()
        // Kept (BORE-181): below Android 13 vibrate takes no VibrationAttributes.
        @Suppress("DEPRECATION")
        vibrator.vibrate(longArrayOf(0, onTime, offTime), 0, audioAttributes)
    }
}
