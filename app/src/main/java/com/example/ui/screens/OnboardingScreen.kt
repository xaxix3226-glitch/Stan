package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoDelete
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.ui.theme.StanBackground
import com.example.ui.theme.StanBorder
import com.example.ui.theme.StanRed
import com.example.ui.theme.StanSurface
import com.example.ui.theme.StanSurfaceHighlight
import com.example.ui.theme.StanTextMuted
import com.example.ui.theme.StanTextPrimary
import com.example.ui.theme.StanTextSecondary

@Composable
fun OnboardingScreen(
    onComplete: () -> Unit
) {
    val context = LocalContext.current
    var step by remember { mutableIntStateOf(1) }

    fun checkPermissionsGranted(): Boolean {
        val storageGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_IMAGES
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }

        val notificationGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        return storageGranted && notificationGranted
    }

    var permissionsGranted by remember { mutableStateOf(checkPermissionsGranted()) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        permissionsGranted = checkPermissionsGranted()
    }

    fun requestPermissions() {
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.READ_MEDIA_IMAGES)
            permissions.add(Manifest.permission.READ_MEDIA_VIDEO)
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            permissions.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            @Suppress("DEPRECATION")
            permissions.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        permissionLauncher.launch(permissions.toTypedArray())
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(StanBackground),
        color = StanBackground
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Step Indicator
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (i in 1..3) {
                    Box(
                        modifier = Modifier
                            .size(width = if (step == i) 28.dp else 10.dp, height = 4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (step == i) StanRed else StanBorder)
                    )
                    if (i < 3) Spacer(modifier = Modifier.width(6.dp))
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Step Content
            AnimatedContent(
                targetState = step,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "onboarding_step"
            ) { currentStep ->
                when (currentStep) {
                    1 -> StepMeetStan()
                    2 -> StepHowItWorks()
                    else -> StepPermissions(
                        permissionsGranted = permissionsGranted,
                        onRequestPermissions = { requestPermissions() }
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Bottom Navigation Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (step > 1) {
                    OutlinedButton(
                        onClick = { step-- },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("onboarding_back_button"),
                        shape = RoundedCornerShape(8.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, StanBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = StanTextSecondary)
                    ) {
                        Text(text = "Back", fontSize = 14.sp)
                    }
                } else {
                    Spacer(modifier = Modifier.width(48.dp))
                }

                Button(
                    onClick = {
                        if (step < 3) {
                            step++
                        } else {
                            onComplete()
                        }
                    },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("onboarding_next_button"),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StanRed,
                        contentColor = Color.White
                    )
                ) {
                    Text(
                        text = if (step < 3) "Next" else "Start Stan",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StepMeetStan() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(StanSurfaceHighlight)
                .border(1.dp, StanBorder, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.AutoDelete,
                contentDescription = null,
                tint = StanRed,
                modifier = Modifier.size(30.dp)
            )
        }

        Spacer(modifier = Modifier.height(28.dp))

        Text(
            text = "Meet Stan",
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            color = StanTextPrimary,
            letterSpacing = (-0.5).sp
        )

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = "Stan automatically cleans up screenshots you don't need forever.",
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium,
            color = StanTextSecondary,
            lineHeight = 26.sp
        )

        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = "Never let your storage fill up with one-time verification codes, temporary receipts, and ephemeral memes.",
            fontSize = 14.sp,
            color = StanTextMuted,
            lineHeight = 22.sp
        )
    }
}

@Composable
private fun StepHowItWorks() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start
    ) {
        Text(
            text = "How it works",
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            color = StanTextPrimary
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "Fast, automatic, and completely offline.",
            fontSize = 14.sp,
            color = StanTextMuted
        )

        Spacer(modifier = Modifier.height(24.dp))

        HowItWorksItem(
            icon = Icons.Default.PhotoLibrary,
            title = "Stan detects new screenshots",
            desc = "Monitors device MediaStore in the background when a new screenshot is saved."
        )

        Spacer(modifier = Modifier.height(16.dp))

        HowItWorksItem(
            icon = Icons.Default.Timer,
            title = "You choose retention time",
            desc = "Pick 10 Min, 1 Hour, 3 Days, 14 Days, or Keep directly from a quick popup."
        )

        Spacer(modifier = Modifier.height(16.dp))

        HowItWorksItem(
            icon = Icons.Default.AutoDelete,
            title = "Stan automatically removes expired items",
            desc = "When the timer hits zero, Stan cleanly purges the screenshot via Android MediaStore."
        )

        Spacer(modifier = Modifier.height(16.dp))

        HowItWorksItem(
            icon = Icons.Default.Security,
            title = "Everything stays on your device",
            desc = "Zero cloud uploads. Zero analytics. 100% private and offline-first."
        )
    }
}

@Composable
private fun HowItWorksItem(icon: ImageVector, title: String, desc: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(StanSurface)
            .border(1.dp, StanBorder, RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(StanSurfaceHighlight),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = StanRed,
                modifier = Modifier.size(18.dp)
            )
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = StanTextPrimary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = desc,
                fontSize = 12.sp,
                color = StanTextSecondary,
                lineHeight = 18.sp
            )
        }
    }
}

@Composable
private fun StepPermissions(
    permissionsGranted: Boolean,
    onRequestPermissions: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start
    ) {
        Text(
            text = "Allow screenshot monitoring",
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            color = StanTextPrimary
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "Stan requires permissions to monitor newly created screenshots and present quick retention prompts.",
            fontSize = 13.sp,
            color = StanTextSecondary,
            lineHeight = 20.sp
        )

        Spacer(modifier = Modifier.height(20.dp))

        // Permission explanation cards
        PermissionReasonCard(
            icon = Icons.Default.PhotoLibrary,
            title = "Media Access",
            desc = "Required to detect when a screenshot file is created and safely read metadata."
        )

        Spacer(modifier = Modifier.height(12.dp))

        PermissionReasonCard(
            icon = Icons.Default.Notifications,
            title = "Notifications",
            desc = "Required to show status and backup retention alerts when a screenshot is taken."
        )

        Spacer(modifier = Modifier.height(12.dp))

        PermissionReasonCard(
            icon = Icons.Default.Security,
            title = "Display Over Other Apps",
            desc = "Required to instantly show the red centered retention popup over any app when you take a screenshot."
        )

        Spacer(modifier = Modifier.height(20.dp))

        if (permissionsGranted) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(StanSurface)
                    .border(1.dp, Color(0xFF22C55E).copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF22C55E)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Core permissions granted",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = StanTextPrimary
                )
            }

            val canSilent = com.example.data.StanPermissionManager.canDeleteDirectly(context)
            if (!canSilent && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(StanSurfaceHighlight)
                        .border(1.dp, StanRed.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Full Storage Control & Silent Delete",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = StanTextPrimary
                        )
                        Text(
                            text = "Grants full storage access so Stan can automatically delete expired screenshots and screen recordings without confirmation dialogs.",
                            fontSize = 11.sp,
                            color = StanTextSecondary,
                            lineHeight = 15.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            com.example.data.StanPermissionManager.launchAllFilesAccess(context)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = StanRed),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.height(34.dp).testTag("onboarding_grant_full_storage_btn")
                    ) {
                        Text("Enable", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            val hasOverlay = com.example.data.StanPermissionManager.hasOverlayPermission(context)
            if (!hasOverlay) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(StanSurfaceHighlight)
                        .border(1.dp, StanRed.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Instant Red Popup (Display Over Apps)",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = StanTextPrimary
                        )
                        Text(
                            text = "Required to instantly show the red popup over any app when you take a screenshot.",
                            fontSize = 11.sp,
                            color = StanTextSecondary,
                            lineHeight = 15.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            try {
                                context.startActivity(com.example.data.StanPermissionManager.getOverlayPermissionIntent(context))
                            } catch (e: Exception) {}
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = StanRed),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Text("Enable", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            Button(
                onClick = onRequestPermissions,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("grant_permissions_button"),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = StanSurfaceHighlight,
                    contentColor = StanRed
                ),
                border = androidx.compose.foundation.BorderStroke(1.dp, StanRed)
            ) {
                Text(
                    text = "Grant Required Permissions",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }
        }
    }
}

@Composable
private fun PermissionReasonCard(
    icon: ImageVector,
    title: String,
    desc: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(StanSurface)
            .border(1.dp, StanBorder, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(StanSurfaceHighlight),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = StanRed,
                modifier = Modifier.size(18.dp)
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = StanTextPrimary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = desc,
                fontSize = 11.sp,
                color = StanTextSecondary,
                lineHeight = 16.sp
            )
        }
    }
}
