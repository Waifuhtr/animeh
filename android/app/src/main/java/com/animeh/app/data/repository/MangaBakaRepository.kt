package com.animeh.app.data.repository

import com.animeh.app.core.AppResult
import com.animeh.app.data.remote.AdminApi
import com.animeh.app.data.remote.ApiErrorMapper
import com.animeh.app.data.remote.dto.JikanImportDto
import com.animeh.app.data.remote.dto.MangaBakaImportRequest
import com.animeh.app.data.remote.dto.MangaBakaSearchDto
import com.animeh.app.data.remote.dto.WorkFieldsDto
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manga and novel details from MangaBaka, through the server.
 *
 * The app never talks to MangaBaka itself: the server caches the answers,
 * names itself to MangaBaka, and writes the catalogue rows.
 */
@Singleton
class MangaBakaRepository @Inject constructor(
    private val api: AdminApi,
) {

    suspend fun search(query: String, kind: String, page: Int = 1): AppResult<MangaBakaSearchDto> =
        ApiErrorMapper.call { api.mangabakaSearch(query, kind, page) }

    suspend fun import(id: Long, publish: Boolean): AppResult<JikanImportDto> =
        ApiErrorMapper.call { api.mangabakaImport(MangaBakaImportRequest(id, publish)) }

    suspend fun entry(id: Long): AppResult<WorkFieldsDto> =
        ApiErrorMapper.call({ it.fields }) { api.mangabakaEntry(id) }
}
