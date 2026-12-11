package isel.dei.pdm.droidmentor

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import data.remote.gemini.GeminiHttpClientFactory
import data.remote.gemini.GeminiMentorProvider
import data.remote.gemini.GeminiStreamingMentorProvider
import data.settings.DataStoreSettingsRepository
import data.local.room.DroidMentorDatabase
import data.local.room.BRANCHING_MIGRATION
import data.local.room.INDEPENDENT_BRANCHES_MIGRATION
import data.local.room.HISTORY_ORGANIZATION_MIGRATION
import data.local.room.PROJECTS_MIGRATION
import data.repository.RoomConversationRepository
import domain.provider.MentorProvider
import domain.repository.ConversationRepository
import domain.repository.SettingsRepository
import platform.connectivity.AndroidConnectivityChecker
import platform.connectivity.AndroidConnectivityObserver
import platform.connectivity.ConnectivityChecker
import platform.connectivity.ConnectivityObserver
import java.io.File

/** Application-level service locator. */
class DroidMentorApplication : Application() {

    private val database: DroidMentorDatabase by lazy {
        Room.databaseBuilder(
            applicationContext,
            DroidMentorDatabase::class.java,
            DroidMentorDatabase.DATABASE_NAME
        ).addMigrations(
            BRANCHING_MIGRATION,
            INDEPENDENT_BRANCHES_MIGRATION,
            HISTORY_ORGANIZATION_MIGRATION,
            PROJECTS_MIGRATION
        ).build()
    }

    val conversations: ConversationRepository by lazy {
        RoomConversationRepository(database)
    }

    // Single DataStore per file.
    // noBackupFilesDir excludes the key from Android backups.
    private val keyStore by lazy {
        PreferenceDataStoreFactory.create(
            produceFile = {
                File(
                    noBackupFilesDir,
                    "droidmentor_gemini.preferences_pb"
                )
            },
        )
    }

    val settings: SettingsRepository by lazy {
        DataStoreSettingsRepository(keyStore)
    }

    val connectivityChecker: ConnectivityChecker by lazy {
        AndroidConnectivityChecker(this)
    }

    val connectivityObserver: ConnectivityObserver by lazy {
        AndroidConnectivityObserver(
            this,
            connectivityChecker
        )
    }

    private val geminiHttpClient by lazy {
        GeminiHttpClientFactory.create()
    }

    // Non-streaming provider.
    val completeMentor: MentorProvider by lazy {
        GeminiMentorProvider(
            client = geminiHttpClient,
            connectivityChecker = connectivityChecker,
        )
    }

    // Streaming provider.
    val streamingMentor: MentorProvider by lazy {
        GeminiStreamingMentorProvider(
            client = geminiHttpClient,
            connectivityChecker = connectivityChecker,
        )
    }

    // Default provider used by the application.
    val mentor: MentorProvider
        get() = streamingMentor
}