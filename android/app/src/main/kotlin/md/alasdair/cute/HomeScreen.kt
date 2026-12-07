package md.alasdair.cute

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import md.alasdair.cute.ui.theme.CuteTheme

@Composable
fun HomeScreen(onLocal: () -> Unit, onOnline: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .safeDrawingPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                stringResource(R.string.home_title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineLarge
            )
            Text(stringResource(R.string.home_subtitle), style = MaterialTheme.typography.bodyLarge)
            Button(
                onClick = onLocal,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium
            ) {
                Column {
                    Text(stringResource(R.string.home_local))
                    Text(stringResource(R.string.home_local_description))
                }
            }
            Button(
                onClick = onOnline,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium
            ) {
                Column {
                    Text(stringResource(R.string.online_play))
                    Text(stringResource(R.string.home_online_description))
                }
            }
        }
    }
}

@Preview
@Composable
private fun HomeScreenPreview() {
    CuteTheme { HomeScreen({}, {}) }
}
