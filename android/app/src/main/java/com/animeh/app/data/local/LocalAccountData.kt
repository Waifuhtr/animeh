package com.animeh.app.data.local

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Everything on this device that belongs to one account, and whose it is.
 *
 * Watch history, the library and the snapshot cache (wallet, profile stats)
 * are personal. Clearing them used to happen only when somebody tapped "sign
 * out"; a session that ended any other way — the server refusing the refresh
 * token, the session revoked from another phone — left the rows behind, and
 * the next account to sign in on the device saw them. Worse, the progress
 * that had not been synced yet was then pushed under the *new* account, which
 * also collected the points for it.
 *
 * Two defences, because either alone has a gap:
 *
 * 1. [wipe] on every way a session can end, explicit or not.
 * 2. [claimFor] on every sign-in: the id of the account the rows belong to is
 *    remembered, and a different account signing in wipes them first. This
 *    catches whatever (1) missed — a crash between the token being dropped
 *    and the tables being cleared, say.
 */
@Singleton
class LocalAccountData @Inject constructor(
    @ApplicationContext context: Context,
    private val database: AnimehDatabase,
    private val avatars: AvatarStore,
) {

    /**
     * Who the rows belong to. Plain preferences: an account id is not a
     * secret, and this must survive the encrypted session store being
     * cleared, which is exactly the moment it is needed.
     */
    private val owner = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    /** Clear every account-owned table. */
    suspend fun wipe() {
        database.progressDao().clear()
        database.libraryDao().clear()
        database.snapshotDao().clear()
        // The account's own face, kept on the phone; just as personal.
        avatars.clear()
        owner.edit().remove(KEY_OWNER).apply()
    }

    /**
     * Make the local rows belong to [userId], wiping them first if they
     * belonged to somebody else.
     */
    suspend fun claimFor(userId: Long) {
        val previous = owner.getLong(KEY_OWNER, NO_OWNER)

        if (previous != NO_OWNER && previous != userId) {
            wipe()
        }

        owner.edit().putLong(KEY_OWNER, userId).apply()
    }

    private companion object {
        const val FILE_NAME = "animeh_local_owner"
        const val KEY_OWNER = "owner_user_id"
        const val NO_OWNER = -1L
    }
}
