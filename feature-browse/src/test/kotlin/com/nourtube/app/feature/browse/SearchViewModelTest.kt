package com.nourtube.app.feature.browse

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.ChannelContent
import com.nourtube.app.core.model.CommentItem
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.VideoDetails
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.SearchHistoryRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    /**
     * Delegates `search`/`searchSuggestions` to caller-supplied suspend lambdas so tests can
     * control when they resolve.
     */
    private class FakeContentSource(
        private val onSearch: suspend (String) -> AppResult<List<Video>> = { AppResult.Success(emptyList()) },
        private val onSuggestions: suspend (String) -> AppResult<List<String>> = { AppResult.Success(emptyList()) },
    ) : ContentSource {
        var searchCallCount = 0
            private set
        var suggestionsCallCount = 0
            private set

        override suspend fun fetchHome(): AppResult<List<Video>> = AppResult.Success(emptyList())
        override suspend fun fetchMusic(): AppResult<List<Video>> = AppResult.Success(emptyList())
        override suspend fun search(query: String): AppResult<List<Video>> {
            searchCallCount++
            return onSearch(query)
        }
        override suspend fun fetchChannel(channelId: String): AppResult<ChannelContent> =
            AppResult.Failure(AppError("not supported in this fake"))
        override suspend fun searchSuggestions(query: String): AppResult<List<String>> {
            suggestionsCallCount++
            return onSuggestions(query)
        }
        override suspend fun fetchVideoDetails(videoId: String): AppResult<VideoDetails> =
            AppResult.Failure(AppError("not supported in this fake"))
        override suspend fun fetchComments(videoId: String): AppResult<List<CommentItem>> =
            AppResult.Failure(AppError("not supported in this fake"))
    }

    /** In-memory fake mirroring [com.nourtube.app.library.impl.SearchHistoryRepositoryImpl]'s newest-first, dedupe-by-move-to-front semantics, without a real DataStore. */
    private class FakeSearchHistoryRepository(initial: List<String> = emptyList()) : SearchHistoryRepository {
        private val state = MutableStateFlow(initial)
        override val history: Flow<List<String>> = state.asStateFlow()

        /** Records every [record] call's argument, in call order -- lets tests assert exactly what/when was recorded. */
        val recordedQueries = mutableListOf<String>()

        override suspend fun record(query: String) {
            recordedQueries += query
            state.value = listOf(query) + state.value.filterNot { it == query }
        }

        override suspend fun clear() {
            state.value = emptyList()
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `initial state is Idle with an empty query and no suggestions`() = runTest {
        val viewModel = SearchViewModel(FakeContentSource(), FakeSearchHistoryRepository(), FakeKidsModeSettings())

        assertEquals("", viewModel.query.value)
        assertEquals(SearchUiState.Idle, viewModel.results.value)
        assertEquals(emptyList<String>(), viewModel.suggestions.value)
    }

    @Test
    fun `onQueryChange updates the query without triggering a search`() = runTest {
        val source = FakeContentSource()
        val viewModel = SearchViewModel(source, FakeSearchHistoryRepository(), FakeKidsModeSettings())

        viewModel.onQueryChange("cats")

        assertEquals("cats", viewModel.query.value)
        assertEquals(SearchUiState.Idle, viewModel.results.value)
        assertEquals(0, source.searchCallCount)
    }

    @Test
    fun `search with a blank query resets to Idle and never calls the source`() = runTest {
        val source = FakeContentSource()
        val viewModel = SearchViewModel(source, FakeSearchHistoryRepository(), FakeKidsModeSettings())
        viewModel.onQueryChange("   ")

        viewModel.search()

        assertEquals(SearchUiState.Idle, viewModel.results.value)
        assertEquals(0, source.searchCallCount)
    }

    @Test
    fun `search shows Loading while the fetch is in flight, then Success on completion`() = runTest {
        val deferred = CompletableDeferred<AppResult<List<Video>>>()
        val viewModel = SearchViewModel(FakeContentSource(onSearch = { deferred.await() }), FakeSearchHistoryRepository(), FakeKidsModeSettings())
        viewModel.onQueryChange("cats")

        viewModel.search()
        assertEquals(SearchUiState.Loading, viewModel.results.value)

        val sample = listOf(Video("1", "Cats compilation", "Channel", "", 100))
        deferred.complete(AppResult.Success(sample))

        assertEquals(SearchUiState.Success(sample), viewModel.results.value)
    }

    @Test
    fun `a search failure surfaces the error message`() = runTest {
        val viewModel = SearchViewModel(
            FakeContentSource(onSearch = { AppResult.Failure(AppError("network is down")) }),
            FakeSearchHistoryRepository(),
            FakeKidsModeSettings(),
        )
        viewModel.onQueryChange("cats")

        viewModel.search()

        assertEquals(SearchUiState.Error("network is down"), viewModel.results.value)
    }

    @Test
    fun `a second search cancels a slower in-flight first search so its result cannot overwrite the newer one`() = runTest {
        val firstCallStarted = CompletableDeferred<Unit>()
        var callCount = 0
        val resultA = listOf(Video("a", "Result A", "Channel", "", 100))
        val resultB = listOf(Video("b", "Result B", "Channel", "", 200))
        val source = FakeContentSource(onSearch = {
            callCount++
            if (callCount == 1) {
                // First call: hangs until the test releases it, simulating a slow request.
                firstCallStarted.await()
                AppResult.Success(resultA)
            } else {
                // Second call: resolves immediately, simulating a faster, more recent request.
                AppResult.Success(resultB)
            }
        })
        val viewModel = SearchViewModel(source, FakeSearchHistoryRepository(), FakeKidsModeSettings())

        viewModel.onQueryChange("slow query")
        viewModel.search()

        viewModel.onQueryChange("fast query")
        viewModel.search()

        assertEquals(SearchUiState.Success(resultB), viewModel.results.value)

        // Letting the slow first request finish must NOT clobber the newer result.
        firstCallStarted.complete(Unit)

        assertEquals(SearchUiState.Success(resultB), viewModel.results.value)
    }

    @Test
    fun `search trims surrounding whitespace before calling the source`() = runTest {
        var receivedQuery: String? = null
        val viewModel = SearchViewModel(
            FakeContentSource(onSearch = { query ->
                receivedQuery = query
                AppResult.Success(emptyList())
            }),
            FakeSearchHistoryRepository(),
            FakeKidsModeSettings(),
        )
        viewModel.onQueryChange("  cats  ")

        viewModel.search()

        assertEquals("cats", receivedQuery)
        assertFalse(viewModel.results.value is SearchUiState.Error)
    }

    @Test
    fun `onQueryChange does not fetch suggestions until the 300ms debounce elapses`() = runTest {
        val source = FakeContentSource(onSuggestions = { AppResult.Success(listOf("cats near me")) })
        val viewModel = SearchViewModel(source, FakeSearchHistoryRepository(), FakeKidsModeSettings())

        viewModel.onQueryChange("cats")
        advanceTimeBy(299)
        runCurrent()
        assertEquals(0, source.suggestionsCallCount)
        assertEquals(emptyList<String>(), viewModel.suggestions.value)

        advanceTimeBy(2)
        runCurrent()
        assertEquals(1, source.suggestionsCallCount)
        assertEquals(listOf("cats near me"), viewModel.suggestions.value)
    }

    @Test
    fun `onQueryChange with a blank query clears suggestions immediately without a network call`() = runTest {
        val source = FakeContentSource()
        val viewModel = SearchViewModel(source, FakeSearchHistoryRepository(), FakeKidsModeSettings())
        viewModel.onQueryChange("cats")

        viewModel.onQueryChange("   ")

        assertEquals(emptyList<String>(), viewModel.suggestions.value)
        advanceTimeBy(500)
        runCurrent()
        assertEquals(0, source.suggestionsCallCount)
    }

    @Test
    fun `a suggestions failure degrades to an empty list rather than an error state`() = runTest {
        val source = FakeContentSource(onSuggestions = { AppResult.Failure(AppError("suggestions down")) })
        val viewModel = SearchViewModel(source, FakeSearchHistoryRepository(), FakeKidsModeSettings())

        viewModel.onQueryChange("cats")
        advanceTimeBy(300)
        runCurrent()

        assertEquals(emptyList<String>(), viewModel.suggestions.value)
    }

    @Test
    fun `a newer keystroke cancels a slower in-flight suggestions fetch so its result cannot overwrite the newer one`() = runTest {
        val firstCallStarted = CompletableDeferred<Unit>()
        var callCount = 0
        val source = FakeContentSource(onSuggestions = {
            callCount++
            if (callCount == 1) {
                // First call: hangs until the test releases it, simulating a slow request.
                firstCallStarted.await()
                AppResult.Success(listOf("slow suggestion"))
            } else {
                // Second call: resolves immediately, simulating a faster, more recent request.
                AppResult.Success(listOf("fast suggestion"))
            }
        })
        val viewModel = SearchViewModel(source, FakeSearchHistoryRepository(), FakeKidsModeSettings())

        viewModel.onQueryChange("slow query")
        advanceTimeBy(300)
        runCurrent()

        viewModel.onQueryChange("fast query")
        advanceTimeBy(300)
        runCurrent()

        assertEquals(listOf("fast suggestion"), viewModel.suggestions.value)

        // Letting the slow first request finish must NOT clobber the newer result.
        firstCallStarted.complete(Unit)
        runCurrent()

        assertEquals(listOf("fast suggestion"), viewModel.suggestions.value)
    }

    @Test
    fun `onSuggestionClick sets the query, clears suggestions, and runs a search`() = runTest {
        val sample = listOf(Video("1", "Cats compilation", "Channel", "", 100))
        val source = FakeContentSource(
            onSearch = { AppResult.Success(sample) },
            onSuggestions = { AppResult.Success(listOf("cats near me")) },
        )
        val viewModel = SearchViewModel(source, FakeSearchHistoryRepository(), FakeKidsModeSettings())
        viewModel.onQueryChange("cat")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf("cats near me"), viewModel.suggestions.value)

        viewModel.onSuggestionClick("cats near me")

        assertEquals("cats near me", viewModel.query.value)
        assertEquals(emptyList<String>(), viewModel.suggestions.value)
        assertEquals(SearchUiState.Success(sample), viewModel.results.value)
        assertEquals(1, source.searchCallCount)
    }

    @Test
    fun `search clears any pending suggestions`() = runTest {
        val source = FakeContentSource(onSuggestions = { AppResult.Success(listOf("cats near me")) })
        val viewModel = SearchViewModel(source, FakeSearchHistoryRepository(), FakeKidsModeSettings())
        viewModel.onQueryChange("cats")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf("cats near me"), viewModel.suggestions.value)

        viewModel.search()

        assertEquals(emptyList<String>(), viewModel.suggestions.value)
    }

    @Test
    fun `history starts with whatever the repository already has`() = runTest {
        val viewModel = SearchViewModel(FakeContentSource(), FakeSearchHistoryRepository(listOf("old search")), FakeKidsModeSettings())

        assertEquals(listOf("old search"), viewModel.history.value)
    }

    @Test
    fun `search records the trimmed query into history`() = runTest {
        val historyRepository = FakeSearchHistoryRepository()
        val viewModel = SearchViewModel(FakeContentSource(), historyRepository, FakeKidsModeSettings())
        viewModel.onQueryChange("  cats  ")

        viewModel.search()

        assertEquals(listOf("cats"), historyRepository.recordedQueries)
        assertEquals(listOf("cats"), viewModel.history.value)
    }

    @Test
    fun `search with a blank query never records anything into history`() = runTest {
        val historyRepository = FakeSearchHistoryRepository()
        val viewModel = SearchViewModel(FakeContentSource(), historyRepository, FakeKidsModeSettings())
        viewModel.onQueryChange("   ")

        viewModel.search()

        assertEquals(emptyList<String>(), historyRepository.recordedQueries)
    }

    @Test
    fun `re-searching an existing query moves it to the front of history instead of duplicating it`() = runTest {
        val historyRepository = FakeSearchHistoryRepository()
        val viewModel = SearchViewModel(FakeContentSource(), historyRepository, FakeKidsModeSettings())
        viewModel.onQueryChange("cats")
        viewModel.search()
        viewModel.onQueryChange("dogs")
        viewModel.search()

        viewModel.onQueryChange("cats")
        viewModel.search()

        assertEquals(listOf("cats", "dogs"), viewModel.history.value)
    }

    @Test
    fun `onHistoryClick sets the query and runs a search, recording it back into history`() = runTest {
        val sample = listOf(Video("1", "Cats compilation", "Channel", "", 100))
        val historyRepository = FakeSearchHistoryRepository(listOf("cats near me"))
        val source = FakeContentSource(onSearch = { AppResult.Success(sample) })
        val viewModel = SearchViewModel(source, historyRepository, FakeKidsModeSettings())

        viewModel.onHistoryClick("cats near me")

        assertEquals("cats near me", viewModel.query.value)
        assertEquals(SearchUiState.Success(sample), viewModel.results.value)
        assertEquals(1, source.searchCallCount)
        assertEquals(listOf("cats near me"), historyRepository.recordedQueries)
    }

    @Test
    fun `clearHistory empties the history`() = runTest {
        val historyRepository = FakeSearchHistoryRepository(listOf("cats", "dogs"))
        val viewModel = SearchViewModel(FakeContentSource(), historyRepository, FakeKidsModeSettings())

        viewModel.clearHistory()

        assertEquals(emptyList<String>(), viewModel.history.value)
    }

    // --- v1.14.0: YouTube Kids Mode ------------------------------------------------------
    //
    // Search is the most direct way past a feed filter: a child who can type reaches all of
    // YouTube no matter what Subscriptions is showing. Results are filtered rather than the search
    // box removed, so searching an approved channel's name still works inside the mode.

    @Test
    fun `search results are restricted to approved channels in kids mode`() = runTest {
        val approved = KIDS_CHANNEL_CATALOG.first().channelId
        val results = listOf(
            Video("kid", "Kids video", "Channel", "", 100, channelId = approved),
            Video("general", "General video", "Channel", "", 100, channelId = "https://www.youtube.com/channel/UCgeneral00000000000000"),
            Video("unknown", "No channel", "Channel", "", 100, channelId = null),
        )
        val viewModel = SearchViewModel(
            FakeContentSource(onSearch = { AppResult.Success(results) }),
            FakeSearchHistoryRepository(),
            FakeKidsModeSettings(enabled = true),
        )

        viewModel.onQueryChange("anything")
        viewModel.search()

        assertEquals(
            SearchUiState.Success(listOf(results[0])),
            viewModel.results.value,
        )
    }

    @Test
    fun `search is unfiltered when kids mode is off`() = runTest {
        val results = listOf(
            Video("general", "General video", "Channel", "", 100, channelId = "https://www.youtube.com/channel/UCgeneral00000000000000"),
        )
        val viewModel = SearchViewModel(
            FakeContentSource(onSearch = { AppResult.Success(results) }),
            FakeSearchHistoryRepository(),
            FakeKidsModeSettings(enabled = false),
        )

        viewModel.onQueryChange("anything")
        viewModel.search()

        assertEquals(SearchUiState.Success(results), viewModel.results.value)
    }
}
