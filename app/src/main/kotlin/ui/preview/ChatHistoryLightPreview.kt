package ui.historyChat.preview

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import ui.historyChat.ChatHistoryScreen
import ui.theme.DroidMentorTheme

@Preview(
    name = "Chat History - Light",
    widthDp = 316,
    heightDp = 844,
    showBackground = true,
)
@Composable
fun ChatHistoryLightPreview() {
    val state = HistoryPreviewFixtures.populated

    DroidMentorTheme(darkTheme = false) {
        ChatHistoryScreen(
            groups = state.groups,
            isLoading = state.isLoading,
            errorMessage = state.errorMessage,
            pendingDeletion = state.pendingDeletion,
            pendingRename = state.pendingRename,
            searchQuery = state.searchQuery,
            hasNoSearchResults = state.hasNoSearchResults,
            onAction = {},
            onSettings = {},
            onAbout = {},
            onTitleClick = {},
        )
    }
}
