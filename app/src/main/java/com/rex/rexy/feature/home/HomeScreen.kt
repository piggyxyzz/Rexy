package com.rex.rexy.feature.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun HomeScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(
                start = 20.dp,
                end = 20.dp,
                bottom = 210.dp
            )
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        HomeHeader()

        Spacer(modifier = Modifier.height(28.dp))

        HomeSectionTitle("Continue listening")
        Spacer(modifier = Modifier.height(12.dp))

        ContinueListeningCard()

        Spacer(modifier = Modifier.height(28.dp))

        HomeSectionTitle("Recently played")
        Spacer(modifier = Modifier.height(12.dp))

        HomeTrackRow(
            title = "Paper Lanterns at Low Altitude",
            artist = "Mira Okonkwo",
            colors = listOf(
                Color(0xFF5EEAD4),
                Color(0xFF134E4A)
            )
        )

        HomeTrackRow(
            title = "Quarter Past Blue",
            artist = "The Lowlight Choir",
            colors = listOf(
                Color(0xFF93A5FF),
                Color(0xFF1E1B4B)
            )
        )

        HomeTrackRow(
            title = "Fieldwork",
            artist = "Sana Duarte",
            colors = listOf(
                Color(0xFFFCD34D),
                Color(0xFF92400E)
            )
        )

        Spacer(modifier = Modifier.height(28.dp))

        HomeSectionTitle("Collections")
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HomeCollectionCard(
                title = "Late Drive",
                colors = listOf(
                    Color(0xFF6EE7B7),
                    Color(0xFF14532D)
                ),
                modifier = Modifier.weight(1f)
            )

            HomeCollectionCard(
                title = "Sunday Slow",
                colors = listOf(
                    Color(0xFFFDE68A),
                    Color(0xFFB45309)
                ),
                modifier = Modifier.weight(1f)
            )

            HomeCollectionCard(
                title = "Focus",
                colors = listOf(
                    Color(0xFFA5B4FC),
                    Color(0xFF312E81)
                ),
                modifier = Modifier.weight(1f)
            )
        }
    }
}