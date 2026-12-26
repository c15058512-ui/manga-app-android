package mihon.feature.support

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.AppBar
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.R
import mihon.core.navigation.CloudSyncRoute
import mihon.core.navigation.LocalNavigator
import mihon.feature.membership.Membership
import java.text.DateFormat
import java.util.Date

@Composable
fun SupportUsScreen() {
    val navigator = LocalNavigator.current
    val activity = LocalActivity.current
    val uriHandler = LocalUriHandler.current
    val state by Membership.state.collectAsState()
    LaunchedEffect(Unit) { Membership.loadPackages() }

    Scaffold(
        topBar = {
            AppBar(
                title = stringResource(if (state.member == true) R.string.member else R.string.go_premium),
                navigateUp = navigator::pop,
            )
        },
    ) { insets ->
        Column(
            modifier = Modifier.padding(insets).verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (state.member == true) {
                Badge { Text(stringResource(R.string.member), modifier = Modifier.padding(4.dp)) }
                Text(stringResource(R.string.premium_benefits), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.premium_active_detail))
                state.expirationMillis?.let { expires ->
                    val formatted = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(expires))
                    Text(
                        stringResource(R.string.premium_renews, formatted),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                OutlinedButton(
                    onClick = { navigator.push(CloudSyncRoute) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.cloud_sync_title))
                }
                OutlinedButton(
                    onClick = { uriHandler.openUri("https://play.google.com/store/account/subscriptions") },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.manage_subscription))
                }
            } else {
                Text(stringResource(R.string.premium_benefits), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.premium_detail))
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                state.message?.let { Text(stringResource(it)) }
                if (state.error && Membership.configured) {
                    OutlinedButton(
                        onClick = { Membership.loadPackages(force = true) },
                        enabled = !state.busy,
                    ) {
                        Text(stringResource(R.string.retry))
                    }
                }
                Text(
                    stringResource(R.string.premium_disclosure),
                    style = MaterialTheme.typography.bodySmall,
                )
                state.packages.forEach { plan ->
                    val label = if (plan.billingPeriod.isNullOrBlank()) {
                        stringResource(R.string.premium_plan, plan.title, plan.formattedPrice)
                    } else {
                        stringResource(
                            R.string.premium_plan_period,
                            plan.title,
                            plan.formattedPrice,
                            formatBillingPeriod(plan.billingPeriod),
                        )
                    }
                    Button(
                        onClick = { activity?.let { Membership.purchase(it, plan.id) } },
                        enabled = !state.busy && activity != null,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(label)
                    }
                }
                TextButton(onClick = Membership::restore, enabled = !state.busy && Membership.configured) {
                    Text(stringResource(R.string.restore_purchases))
                }
                if (!BuildConfig.IS_FOSS) {
                    OutlinedButton(
                        onClick = { navigator.push(CloudSyncRoute) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.cloud_sync_title))
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { uriHandler.openUri(BuildConfig.PRIVACY_POLICY_URL) }) {
                    Text(stringResource(R.string.privacy_policy))
                }
                TextButton(onClick = { uriHandler.openUri(BuildConfig.TERMS_URL) }) {
                    Text(stringResource(R.string.terms_of_service))
                }
            }
        }
    }
}

@Composable
private fun formatBillingPeriod(isoPeriod: String): String = when (isoPeriod.uppercase()) {
    "P1W" -> stringResource(R.string.period_week)
    "P1M" -> stringResource(R.string.period_month)
    "P3M" -> stringResource(R.string.period_quarter)
    "P6M" -> stringResource(R.string.period_half_year)
    "P1Y" -> stringResource(R.string.period_year)
    else -> isoPeriod
}
