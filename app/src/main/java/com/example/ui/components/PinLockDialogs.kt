package com.example.ui.components

import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.security.PinLockManager
import com.example.security.PinVerifyResult
import com.example.ui.theme.StanBackground
import com.example.ui.theme.StanBorder
import com.example.ui.theme.StanRed
import com.example.ui.theme.StanRedContainer
import com.example.ui.theme.StanRedLight
import com.example.ui.theme.StanSurface
import com.example.ui.theme.StanSurfaceHighlight
import com.example.ui.theme.StanTextMuted
import com.example.ui.theme.StanTextPrimary
import com.example.ui.theme.StanTextSecondary
import kotlinx.coroutines.delay

enum class PinDialogMode {
    SETUP,
    CHANGE,
    DISABLE,
    UNLOCK
}

object BiometricAuthHelper {

    fun canUseBiometrics(context: Context): Boolean {
        val manager = BiometricManager.from(context)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        return manager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun canUseDeviceCredential(context: Context): Boolean {
        val manager = BiometricManager.from(context)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            manager.canAuthenticate(BiometricManager.Authenticators.DEVICE_CREDENTIAL) ==
                BiometricManager.BIOMETRIC_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            manager.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS ||
                (context.getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager)
                    ?.isDeviceSecure == true
        }
    }

    fun promptBiometricUnlock(
        activity: FragmentActivity,
        title: String = "Unlock previews",
        subtitle: String = "Use your fingerprint or face, or cancel to enter your PIN",
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    if (errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                        errorCode != BiometricPrompt.ERROR_USER_CANCELED
                    ) {
                        onError(errString.toString())
                    }
                }
            }
        )

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText("Use PIN")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK
            )
            .build()

        prompt.authenticate(info)
    }

    fun promptDeviceCredentialForReset(
        activity: FragmentActivity,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (!canUseDeviceCredential(activity)) {
            onError("No phone screen lock is set up. Enable a screen lock in Android Settings to reset your PIN.")
            return
        }
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
                    ) {
                        onError(errString.toString())
                    }
                }
            }
        )

        val builder = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Verify device ownership")
            .setSubtitle("Use your phone's screen lock to reset Stan's PIN")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        } else {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        }
        prompt.authenticate(builder.build())
    }
}

private enum class PinFlowStep {
    VERIFY_CURRENT,
    ENTER_NEW,
    CONFIRM_NEW
}

@Composable
fun PinLockDialog(
    mode: PinDialogMode,
    onDismiss: () -> Unit,
    onSuccess: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val pinState by PinLockManager.stateFlow.collectAsState()

    var step by remember(mode) {
        mutableStateOf(
            when (mode) {
                PinDialogMode.SETUP -> PinFlowStep.ENTER_NEW
                PinDialogMode.CHANGE, PinDialogMode.DISABLE, PinDialogMode.UNLOCK -> PinFlowStep.VERIFY_CURRENT
            }
        )
    }

    var enteredPin by remember(step) { mutableStateOf("") }
    var pendingNewPin by remember(mode) { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val lockoutRemainingMs = (pinState.lockoutUntilMs - nowMs).coerceAtLeast(0L)
    val isLockedOut = lockoutRemainingMs > 0L

    LaunchedEffect(pinState.lockoutUntilMs) {
        while (pinState.lockoutUntilMs > System.currentTimeMillis()) {
            nowMs = System.currentTimeMillis()
            delay(250L)
        }
        nowMs = System.currentTimeMillis()
    }

    // Automatically offer biometric prompt on UNLOCK if enabled and not locked out
    val canOfferBiometric = mode == PinDialogMode.UNLOCK &&
        pinState.useBiometrics &&
        activity != null &&
        BiometricAuthHelper.canUseBiometrics(context)

    LaunchedEffect(mode, canOfferBiometric) {
        if (canOfferBiometric && !isLockedOut && activity != null) {
            BiometricAuthHelper.promptBiometricUnlock(
                activity = activity,
                onSuccess = {
                    PinLockManager.markUnlockedByBiometric(context)
                    onSuccess()
                },
                onError = { msg -> errorMessage = msg }
            )
        }
    }

    val title = when (mode) {
        PinDialogMode.SETUP -> if (step == PinFlowStep.ENTER_NEW) "Create a PIN" else "Confirm your PIN"
        PinDialogMode.CHANGE -> when (step) {
            PinFlowStep.VERIFY_CURRENT -> "Enter current PIN"
            PinFlowStep.ENTER_NEW -> "Enter new PIN"
            PinFlowStep.CONFIRM_NEW -> "Confirm new PIN"
        }
        PinDialogMode.DISABLE -> "Turn off PIN"
        PinDialogMode.UNLOCK -> "Unlock previews"
    }

    val subtitle = when {
        isLockedOut -> "Too many wrong attempts. Try again in ${(lockoutRemainingMs + 999L) / 1000L}s."
        step == PinFlowStep.ENTER_NEW -> "Choose 4 to 6 digits to protect screenshot previews"
        step == PinFlowStep.CONFIRM_NEW -> "Re-enter the same PIN to confirm"
        mode == PinDialogMode.DISABLE -> "Enter your current PIN to turn off protection"
        else -> "Enter your 4 to 6 digit PIN"
    }

    val submitCurrentStep: () -> Unit = {
        if (!isLockedOut) {
            when (step) {
                PinFlowStep.VERIFY_CURRENT -> {
                    val result = if (mode == PinDialogMode.DISABLE) {
                        PinLockManager.disablePin(context, enteredPin)
                    } else {
                        PinLockManager.verifyPin(
                            context = context,
                            candidatePin = enteredPin,
                            unlockOnSuccess = mode == PinDialogMode.UNLOCK
                        )
                    }
                    when (result) {
                        is PinVerifyResult.Success -> {
                            errorMessage = null
                            if (mode == PinDialogMode.CHANGE) {
                                enteredPin = ""
                                step = PinFlowStep.ENTER_NEW
                            } else {
                                onSuccess()
                            }
                        }
                        is PinVerifyResult.InvalidFormat -> {
                            errorMessage = "Enter 4 to 6 digits"
                        }
                        is PinVerifyResult.WrongPin -> {
                            enteredPin = ""
                            errorMessage = "Wrong PIN · ${result.attemptsRemaining} attempts left"
                        }
                        is PinVerifyResult.LockedOut -> {
                            enteredPin = ""
                            nowMs = System.currentTimeMillis()
                            errorMessage = "Locked for ${(result.remainingMs + 999L) / 1000L}s"
                        }
                    }
                }
                PinFlowStep.ENTER_NEW -> {
                    if (!PinLockManager.isValidPinFormat(enteredPin)) {
                        errorMessage = "PIN must be 4 to 6 digits"
                    } else {
                        pendingNewPin = enteredPin
                        enteredPin = ""
                        errorMessage = null
                        step = PinFlowStep.CONFIRM_NEW
                    }
                }
                PinFlowStep.CONFIRM_NEW -> {
                    if (enteredPin != pendingNewPin) {
                        enteredPin = ""
                        errorMessage = "PINs didn't match. Try again."
                    } else if (PinLockManager.setPin(context, pendingNewPin)) {
                        errorMessage = null
                        onSuccess()
                    } else {
                        errorMessage = "Could not save PIN"
                    }
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .clip(RoundedCornerShape(24.dp))
                .border(1.dp, StanBorder, RoundedCornerShape(24.dp))
                .testTag("pin_lock_dialog"),
            color = StanSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = StanRedLight,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = title,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = StanTextPrimary
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("pin_dialog_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Cancel",
                            tint = StanTextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = if (isLockedOut) StanRedLight else StanTextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )

                Spacer(modifier = Modifier.height(16.dp))

                // 6-slot PIN indicator dots (minimum 4 filled to continue)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(PinLockManager.MAX_PIN_LENGTH) { idx ->
                        val filled = idx < enteredPin.length
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        filled -> StanRed
                                        idx < PinLockManager.MIN_PIN_LENGTH -> StanSurfaceHighlight
                                        else -> StanBackground
                                    }
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (filled) StanRedLight else StanBorder,
                                    shape = CircleShape
                                )
                        )
                    }
                }

                if (errorMessage != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = errorMessage.orEmpty(),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = StanRedLight,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("pin_error_text")
                    )
                } else {
                    Spacer(modifier = Modifier.height(18.dp))
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Keypad grid (1-9, biometric/blank, 0, backspace)
                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9")
                )
                rows.forEach { rowDigits ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        rowDigits.forEach { digit ->
                            PinKeypadButton(
                                label = digit,
                                enabled = !isLockedOut && enteredPin.length < PinLockManager.MAX_PIN_LENGTH,
                                onClick = {
                                    errorMessage = null
                                    enteredPin += digit
                                }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (canOfferBiometric && activity != null) {
                        Surface(
                            modifier = Modifier
                                .size(60.dp)
                                .clip(CircleShape)
                                .border(1.dp, StanBorder, CircleShape)
                                .clickable(enabled = !isLockedOut) {
                                    BiometricAuthHelper.promptBiometricUnlock(
                                        activity = activity,
                                        onSuccess = {
                                            PinLockManager.markUnlockedByBiometric(context)
                                            onSuccess()
                                        },
                                        onError = { msg -> errorMessage = msg }
                                    )
                                }
                                .testTag("pin_biometric_btn"),
                            color = StanSurfaceHighlight
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Fingerprint,
                                    contentDescription = "Use fingerprint or face",
                                    tint = StanRedLight,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.size(60.dp))
                    }

                    PinKeypadButton(
                        label = "0",
                        enabled = !isLockedOut && enteredPin.length < PinLockManager.MAX_PIN_LENGTH,
                        onClick = {
                            errorMessage = null
                            enteredPin += "0"
                        }
                    )

                    Surface(
                        modifier = Modifier
                            .size(60.dp)
                            .clip(CircleShape)
                            .border(1.dp, StanBorder, CircleShape)
                            .clickable(enabled = enteredPin.isNotEmpty() && !isLockedOut) {
                                enteredPin = enteredPin.dropLast(1)
                                errorMessage = null
                            }
                            .testTag("pin_backspace_btn"),
                        color = StanBackground
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Backspace,
                                contentDescription = "Delete digit",
                                tint = StanTextSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = submitCurrentStep,
                    enabled = !isLockedOut && enteredPin.length in PinLockManager.MIN_PIN_LENGTH..PinLockManager.MAX_PIN_LENGTH,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("pin_submit_btn"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StanRed,
                        contentColor = Color.White,
                        disabledContainerColor = StanSurfaceHighlight,
                        disabledContentColor = StanTextMuted
                    )
                ) {
                    val label = when {
                        step == PinFlowStep.ENTER_NEW -> "Continue"
                        step == PinFlowStep.CONFIRM_NEW -> "Save PIN"
                        mode == PinDialogMode.DISABLE -> "Turn off PIN"
                        else -> "Unlock"
                    }
                    Text(text = label, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }

                if ((mode == PinDialogMode.UNLOCK || mode == PinDialogMode.CHANGE || mode == PinDialogMode.DISABLE) &&
                    activity != null
                ) {
                    Spacer(modifier = Modifier.height(4.dp))
                    TextButton(
                        onClick = {
                            BiometricAuthHelper.promptDeviceCredentialForReset(
                                activity = activity,
                                onSuccess = {
                                    PinLockManager.resetPinAfterDeviceCredentialAuth(context)
                                    onSuccess()
                                },
                                onError = { msg -> errorMessage = msg }
                            )
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("pin_forgot_btn")
                    ) {
                        Text(
                            text = "Forgot PIN? Reset with phone lock",
                            fontSize = 12.sp,
                            color = StanTextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PinKeypadButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .size(60.dp)
            .clip(CircleShape)
            .border(1.dp, StanBorder, CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .testTag("pin_key_$label"),
        color = if (enabled) StanSurfaceHighlight else StanBackground
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = if (enabled) StanTextPrimary else StanTextMuted
            )
        }
    }
}
