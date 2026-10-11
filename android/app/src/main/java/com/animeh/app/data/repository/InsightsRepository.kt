package com.animeh.app.data.repository

import com.animeh.app.core.AppResult
import com.animeh.app.data.local.SnapshotCache
import com.animeh.app.data.remote.ApiErrorMapper
import com.animeh.app.data.remote.PublicApi
import com.animeh.app.data.remote.UserApi
import com.animeh.app.data.remote.dto.ActivityItemDto
import com.animeh.app.data.remote.dto.PrivacyRequest
import com.animeh.app.data.remote.dto.RecapDto
import com.animeh.app.data.remote.dto.ScheduleDto
import javax.inject.Inject
import javax.inject.Singleton

/** The release calendar, friends' activity, the recap and the sharing switch. */
@Singleton
class InsightsRepository @Inject constructor(
    private val publicApi: PublicApi,
    private val userApi: UserApi,
    private val snapshotCache: SnapshotCache,
) {

    suspend fun cachedSchedule(): ScheduleDto? = snapshotCache.read(SCHEDULE_KEY)

    suspend fun schedule(): AppResult<ScheduleDto> =
        ApiErrorMapper.call { publicApi.schedule() }
            .also { if (it is AppResult.Success) snapshotCache.write(SCHEDULE_KEY, it.data) }

    suspend fun activity(): AppResult<List<ActivityItemDto>> =
        ApiErrorMapper.call({ it.items }) { userApi.activity() }

    suspend fun shareActivity(): AppResult<Boolean> =
        ApiErrorMapper.call({ it.shareActivity }) { userApi.privacy() }

    suspend fun setShareActivity(value: Boolean): AppResult<Boolean> =
        ApiErrorMapper.call({ it.shareActivity }) { userApi.setPrivacy(PrivacyRequest(value)) }

    suspend fun recap(period: String): AppResult<RecapDto> =
        ApiErrorMapper.call { userApi.recap(period) }

    private companion object {
        const val SCHEDULE_KEY = "schedule"
    }
}
