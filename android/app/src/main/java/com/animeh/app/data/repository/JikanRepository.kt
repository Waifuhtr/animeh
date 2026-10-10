package com.animeh.app.data.repository

import com.animeh.app.core.AppResult
import com.animeh.app.data.remote.AdminApi
import com.animeh.app.data.remote.ApiErrorMapper
import com.animeh.app.data.remote.dto.JikanImportDto
import com.animeh.app.data.remote.dto.JikanImportRequest
import com.animeh.app.data.remote.dto.JikanSearchDto
import com.animeh.app.data.remote.dto.JikanSettingsDto
import com.animeh.app.data.remote.dto.JikanSettingsRequest
import com.animeh.app.data.remote.dto.WorkFieldsDto
import javax.inject.Inject
import javax.inject.Singleton

/**
 * MyAnimeList, through the server's jikan-edge integration.
 *
 * The app never talks to Jikan itself: the server caches the answers, keeps
 * the address in one place, and writes the catalogue rows.
 */
@Singleton
class JikanRepository @Inject constructor(
    private val api: AdminApi,
) {

    suspend fun search(query: String, kind: String, page: Int = 1): AppResult<JikanSearchDto> =
        ApiErrorMapper.call { api.jikanSearch(query, kind, page) }

    suspend fun import(malId: Long, kind: String, publish: Boolean): AppResult<JikanImportDto> =
        ApiErrorMapper.call { api.jikanImport(JikanImportRequest(malId, kind, publish)) }

    suspend fun entry(malId: Long, kind: String): AppResult<WorkFieldsDto> =
        ApiErrorMapper.call({ it.fields }) { api.jikanEntry(malId, kind) }

    suspend fun settings(): AppResult<JikanSettingsDto> =
        ApiErrorMapper.call { api.jikanSettings() }

    suspend fun saveSettings(enabled: Boolean, baseUrl: String): AppResult<JikanSettingsDto> =
        ApiErrorMapper.call { api.saveJikanSettings(JikanSettingsRequest(enabled, baseUrl)) }
}
