package com.meteocool.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.meteocool.R
import com.meteocool.push.PushSupport
import com.meteocool.ui.components.MessageDialog
import com.meteocool.ui.components.screenInsets

enum class OnboardingPage { WELCOME, LOCATION, ALERTS }

private class Feature(@param:DrawableRes val icon: Int, @param:StringRes val title: Int, @param:StringRes val text: Int)

private val FEATURES = listOf(
    Feature(R.drawable.ic_feature_radar, R.string.onboarding_feature_radar_title, R.string.onboarding_feature_radar_text),
    Feature(R.drawable.ic_feature_wind, R.string.onboarding_feature_nowcast_title, R.string.onboarding_feature_nowcast_text),
    Feature(R.drawable.ic_feature_bell, R.string.rain_alerts, R.string.onboarding_feature_alerts_text),
    Feature(R.drawable.ic_feature_heart, R.string.onboarding_feature_free_title, R.string.onboarding_feature_free_text),
).filter { PushSupport.available || it.icon != R.drawable.ic_feature_bell } // No push, no rain alerts.

@Composable
fun OnboardingScreen(
    page: OnboardingPage,
    canGoBack: Boolean,
    askingForBackground: Boolean,
    onPrimary: () -> Unit,
    onSkip: () -> Unit,
    onBack: () -> Unit,
    onBackground: (Boolean) -> Unit,
) {
    BackHandler(enabled = canGoBack, onBack = onBack)
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.windowInsetsPadding(screenInsets).padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedContent(page, Modifier.weight(1f), label = "page") { shown ->
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 40.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when (shown) {
                        OnboardingPage.WELCOME -> Welcome()
                        OnboardingPage.LOCATION -> Question(
                            R.drawable.ic_location_active, R.string.location_access, R.string.onboarding_location_permission,
                        )
                        OnboardingPage.ALERTS -> {
                            Question(R.drawable.ic_feature_bell, R.string.rain_alerts, R.string.onboarding_notification_text)
                            Words(R.string.onboarding_settings_footnote, MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            Button(onClick = onPrimary, Modifier.widthIn(max = PageWidth).fillMaxWidth().padding(top = 8.dp).heightIn(min = 56.dp)) {
                Text(
                    stringResource(
                        when (page) {
                            OnboardingPage.WELCOME -> R.string.action_continue
                            OnboardingPage.LOCATION -> R.string.allow_location_access
                            OnboardingPage.ALERTS -> R.string.tell_me_before_it_rains
                        }
                    ),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            if (page != OnboardingPage.WELCOME) {
                TextButton(onClick = onSkip, Modifier.widthIn(max = PageWidth).fillMaxWidth().padding(vertical = 8.dp).heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.action_not_now))
                }
            } else {
                Column(Modifier.padding(bottom = 16.dp)) {}
            }
        }
    }
    if (askingForBackground) {
        MessageDialog(
            stringResource(R.string.background_location_rationale),
            onDismiss = { onBackground(false) },
            title = stringResource(R.string.background_location_title),
            confirm = stringResource(R.string.action_continue),
            dismiss = stringResource(R.string.action_not_now),
            cancelable = false,
        ) { onBackground(true) }
    }
}

private val PageWidth: Dp = 480.dp

@Composable
private fun Title(@StringRes text: Int) {
    Text(
        stringResource(text),
        Modifier.semantics { heading() },
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.headlineMedium,
    )
}

@Composable
private fun Words(@StringRes text: Int, style: TextStyle) {
    Text(
        stringResource(text),
        Modifier.widthIn(max = PageWidth),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        style = style,
    )
}

/** What meteocool is. */
@Composable
private fun Welcome() {
    Image(painterResource(R.drawable.intro_sun_rain), contentDescription = null, Modifier.size(160.dp))
    Title(R.string.onboarding_welcome_title)
    Column(Modifier.widthIn(max = PageWidth).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        FEATURES.forEach { feature ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Badge(feature.icon, 44.dp)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(feature.title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(feature.text),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

/** One permission, and what it is for. */
@Composable
private fun Question(@DrawableRes icon: Int, @StringRes title: Int, @StringRes text: Int) {
    Badge(icon, 96.dp, Modifier.padding(top = 24.dp, bottom = 8.dp))
    Title(title)
    Words(text, MaterialTheme.typography.bodyLarge)
}

@Composable
private fun Badge(@DrawableRes icon: Int, size: Dp, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier.size(size), shape = CircleShape, color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
        Icon(painterResource(icon), contentDescription = null, Modifier.padding(size / 4))
    }
}
