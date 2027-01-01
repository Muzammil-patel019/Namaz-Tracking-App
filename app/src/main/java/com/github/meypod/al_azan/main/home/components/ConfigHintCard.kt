package com.github.meypod.al_azan.main.home.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.runtime.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.TextButton
import com.github.meypod.al_azan.core.util.android.LocationUtils
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.meypod.al_azan.R
import com.github.meypod.al_azan.core.presentation.AlAzanTheme
import androidx.compose.ui.graphics.luminance
import com.github.meypod.al_azan.core.presentation.components.glassPanel

@Composable
fun ConfigHintCard(
    missingLocation: Boolean,
    missingCalculation: Boolean,
    onLocationClick: () -> Unit,
    onCalculationClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Setup is complete, but the location and method together define no times. */
    unresolvableTimes: Boolean = false,
    onDetected: ((Double, Double) -> Unit)? = null,
) {
    Surface(
        modifier = modifier.glassPanel(28.dp, MaterialTheme.colorScheme.surface.luminance() < .4f),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surface.copy(alpha = .44f),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(dimensionResource(R.dimen.element_padding)),
            verticalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.element_padding)),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(dimensionResource(R.dimen.icon_padding)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(R.drawable.info_variant_outline),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    stringResource(
                        if (unresolvableTimes) R.string.prayer_times_unresolvable_hint else R.string.prayer_times_unavailable_hint,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (missingLocation) {
                if (onDetected != null) DetectLocation(onDetected)
                TextButton(onClick = onLocationClick, modifier = Modifier.fillMaxWidth()) {
                    Icon(
                        painterResource(R.drawable.map_marker),
                        contentDescription = null,
                        modifier = Modifier.padding(end = dimensionResource(R.dimen.icon_padding)),
                    )
                    Text(stringResource(R.string.set_location_hint))
                }
            }
            if (missingCalculation || unresolvableTimes) {
                Button(onClick = onCalculationClick, modifier = Modifier.fillMaxWidth()) {
                    Icon(
                        painterResource(R.drawable.settings),
                        contentDescription = null,
                        modifier = Modifier.padding(end = dimensionResource(R.dimen.icon_padding)),
                    )
                    Text(stringResource(R.string.set_calculation_hint))
                }
            }
        }
    }
}

@Preview
@Composable
private fun ConfigHintCardPreview() {
    AlAzanTheme {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            ConfigHintCard(
                missingLocation = true,
                missingCalculation = true,
                onLocationClick = {},
                onCalculationClick = {},
            )
            ConfigHintCard(
                missingLocation = false,
                missingCalculation = true,
                onLocationClick = {},
                onCalculationClick = {},
            )
            ConfigHintCard(
                missingLocation = false,
                missingCalculation = false,
                onLocationClick = {},
                onCalculationClick = {},
                unresolvableTimes = true,
            )
        }
    }
}

@Composable
private fun DetectLocation(onDetected: (Double, Double) -> Unit) {
    val context = LocalContext.current
    var locating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.none { it }) {
            error = "Permission denied. Choose a city manually below."
        } else {
            locating = true
            scope.launch {
                try {
                    val fix = LocationUtils.requestCurrentLocation(context, forceFresh = true).getOrThrow()
                    onDetected(fix.latitude, fix.longitude)
                } catch (_: Exception) {
                    error = "Could not get a fix. Turn on location or choose a city below."
                } finally { locating = false }
            }
        }
    }
    Button(enabled = !locating, modifier = Modifier.fillMaxWidth(), onClick = {
        error = null
        if (!LocationUtils.isLocationEnabled(context)) error = "Turn on location or choose a city below."
        else request.launch(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.ACCESS_FINE_LOCATION))
    }) { Text(if (locating) "Finding location…" else "Use my location once") }
    error?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}
