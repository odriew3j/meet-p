package io.github.odriew3j.meetp.data.di

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.odriew3j.meetp.data.network.OkHttpMeetingTransport
import io.github.odriew3j.meetp.data.preferences.DataStorePreferencesRepository
import io.github.odriew3j.meetp.domain.repository.MeetingTransport
import io.github.odriew3j.meetp.domain.repository.PreferencesRepository
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AppBindingsModule {
    @Binds
    @Singleton
    abstract fun bindMeetingTransport(impl: OkHttpMeetingTransport): MeetingTransport

    @Binds
    @Singleton
    abstract fun bindPreferencesRepository(impl: DataStorePreferencesRepository): PreferencesRepository
}

@Module
@InstallIn(SingletonComponent::class)
object NetworkProvidesModule {

    /**
     * Provides a shared [OkHttpClient] with 10 s WebSocket ping interval matching
     * `ping_interval=10, ping_timeout=10` in `meetp/server.py`.
     *
     * TLS verification uses the platform defaults (restricted to system CAs in release
     * via `network_security_config.xml`); certificate checks are never disabled.
     */
    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .pingInterval(10, TimeUnit.SECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // Required for long-lived WebSockets
        .writeTimeout(10, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false) // Reconnect is managed explicitly with exponential backoff
        .build()
}
