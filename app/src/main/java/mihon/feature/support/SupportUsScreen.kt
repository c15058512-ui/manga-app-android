package mihon.feature.support

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.AppBar
import eu.kanade.tachiyomi.R
import mihon.core.navigation.LocalNavigator
import mihon.feature.membership.Membership

@Composable
fun SupportUsScreen() {
    val navigator = LocalNavigator.current
    val activity = LocalActivity.current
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
            }
            Text(stringResource(R.string.premium_benefits), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.premium_detail))
            Text(stringResource(R.string.premium_cloud), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.premium_cloud_detail))
            if (state.member != true) {
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                state.message?.let { Text(stringResource(it)) }
                state.packages.forEach { plan ->
                    Button(
                        onClick = { activity?.let { Membership.purchase(it, plan) } },
                        enabled = !state.busy && activity != null,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.premium_plan, plan.product.name, plan.product.price.formatted))
                    }
                }
                TextButton(onClick = Membership::restore, enabled = !state.busy && Membership.configured) {
                    Text(stringResource(R.string.restore_purchases))
                }
            }
        }
    }
}
