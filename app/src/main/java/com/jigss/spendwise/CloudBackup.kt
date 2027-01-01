package com.jigss.spendwise

import android.app.Activity
import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.datastore.preferences.core.edit
import com.google.android.gms.tasks.Task
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.jigss.spendwise.data.TransactionEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Date
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// Google login and online backup.
//
// What goes online: name, amount, category, note and date of transactions you saved, and your budget.
// What never goes online: bank messages, account numbers, balance, photos,
// and detected payments that are still waiting for Yes or No.

// ---------------- comparing the phone with the backup ----------------

// One transaction as it is in the backup. entity is null when it was deleted.
internal class CloudRow(val id: Long, val entity: TransactionEntity?)

internal class MergePlan(
    val saveOnPhone: List<TransactionEntity>,
    val deleteOnPhone: List<Long>,
    val upload: List<TransactionEntity>,
    val uploadDeleted: List<Long>
)

// changedHere: ids changed on this phone that the backup does not know about yet
internal fun planMerge(
    phone: List<TransactionEntity>,
    cloud: List<CloudRow>,
    changedHere: Set<Long>,
    full: Boolean
): MergePlan {
    val onPhone = phone.associateBy { it.id }
    val inCloud = cloud.map { it.id }.toSet()
    val save = mutableListOf<TransactionEntity>()
    val delete = mutableListOf<Long>()

    cloud.forEach { row ->
        if (row.id in changedHere) return@forEach
        val mine = onPhone[row.id]
        if (row.entity == null) {
            if (mine != null) delete.add(row.id)
        } else {
            // Messages and photos are only on the phone, so keep them
            val merged = row.entity.copy(
                message = mine?.message ?: "",
                photo = mine?.photo ?: ""
            )
            if (merged != mine) save.add(merged)
        }
    }

    val upload = phone.filter {
        it.id in changedHere || (full && it.id !in inCloud)
    }
    return MergePlan(save, delete, upload, changedHere.filter { it !in onPhone })
}

internal fun toCloud(t: TransactionEntity): Map<String, Any?> = mapOf(
    "title" to t.title,
    "amountPaise" to t.amountPaise,
    "category" to t.category,
    "isIncome" to t.isIncome,
    "isUserAdded" to t.isUserAdded,
    "dateMillis" to t.dateMillis,
    "note" to t.note,
    "cash" to t.cash,
    "deleted" to false,
    "updatedAt" to FieldValue.serverTimestamp()
)

private fun deletedMark(): Map<String, Any?> = mapOf(
    "deleted" to true,
    "updatedAt" to FieldValue.serverTimestamp()
)

private fun fromCloud(d: DocumentSnapshot): CloudRow? {
    val id = d.id.toLongOrNull() ?: return null
    if (d.getBoolean("deleted") == true) return CloudRow(id, null)
    val amount = d.getLong("amountPaise") ?: return null
    return CloudRow(
        id,
        TransactionEntity(
            id = id,
            title = d.getString("title") ?: "",
            amountPaise = amount,
            category = d.getString("category") ?: "",
            isIncome = d.getBoolean("isIncome") ?: false,
            isUserAdded = d.getBoolean("isUserAdded") ?: true,
            dateMillis = d.getLong("dateMillis"),
            message = "",
            note = d.getString("note") ?: "",
            photo = "",
            cash = d.getBoolean("cash") ?: false
        )
    )
}

// Waits for a Firebase task to finish
private suspend fun <T> Task<T>.awaitDone(): T = suspendCancellableCoroutine { c ->
    addOnCompleteListener { t ->
        if (t.isSuccessful) c.resume(t.result)
        else c.resumeWithException(t.exception ?: IllegalStateException("Task was cancelled"))
    }
}

private class SlowInternet : Exception("The internet is too slow")

private suspend fun <T : Any> Task<T>.awaitOnline(): T =
    withTimeoutOrNull(30_000) { awaitDone() } ?: throw SlowInternet()

// ---------------- login and backup ----------------

sealed class LoginResult {
    object Ok : LoginResult()
    object Cancelled : LoginResult()
    class Failed(val message: String) : LoginResult()
}

sealed class BackupResult {
    object Done : BackupResult()
    object NotLoggedIn : BackupResult()

    // This phone has transactions that belong to a different login
    class OtherAccount(val count: Int) : BackupResult()
    class Failed(val message: String) : BackupResult()
}

object CloudBackup {
    private const val TAG = "SpendwiseBackup"
    private const val OWNER = "owner"           // the login that this phone's data belongs to
    private const val JOINED = "joined"         // true after the first complete backup
    private const val LAST_SEEN = "last_seen"   // newest change already read from the backup
    private const val LAST_DONE = "last_done"   // shown on the Backup page
    private const val WAITING = "waiting"       // ids to upload later
    private const val BUDGET_WAITING = "budget_waiting"

    // Shown on the screen
    var loggedIn by mutableStateOf(false)
        private set
    var name by mutableStateOf("")
        private set
    var email by mutableStateOf("")
        private set
    var lastBackup by mutableStateOf(0L)
        private set
    var working by mutableStateOf(false)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val oneAtATime = Mutex()

    // Only changed on the TransactionStore thread
    @Volatile
    private var merging = false

    private fun box(context: Context) =
        context.applicationContext.getSharedPreferences("cloud_backup", Context.MODE_PRIVATE)

    private fun userDoc(uid: String) =
        FirebaseFirestore.getInstance().collection("users").document(uid)

    private fun txDocs(uid: String) = userDoc(uid).collection("transactions")

    private fun currentUid(): String? = FirebaseAuth.getInstance().currentUser?.uid

    // The login id, only when this phone's data belongs to it
    private fun activeUid(context: Context): String? =
        currentUid()?.takeIf { it == box(context).getString(OWNER, null) }

    fun refresh(context: Context) {
        val user = FirebaseAuth.getInstance().currentUser
        loggedIn = user != null
        name = user?.displayName ?: ""
        email = user?.email ?: ""
        lastBackup = box(context).getLong(LAST_DONE, 0L)
    }

    fun hasBackupElsewhere(context: Context): Boolean =
        currentUid() == null && box(context).getString(OWNER, null) != null

    // ---- ids that still have to be uploaded ----

    @Synchronized
    private fun waitingIds(context: Context): Set<Long> =
        box(context).getStringSet(WAITING, emptySet()).orEmpty()
            .mapNotNull { it.toLongOrNull() }.toSet()

    @Synchronized
    private fun changeWaiting(context: Context, add: Set<Long>, remove: Set<Long> = emptySet()) {
        val now = waitingIds(context) - remove + add
        box(context).edit().putStringSet(WAITING, now.map { it.toString() }.toSet()).apply()
    }

    // ---- called by TransactionStore after every change on the phone ----

    internal fun onSaved(context: Context, t: TransactionEntity) =
        onChange(context, t.id) { toCloud(t) }

    internal fun onDeleted(context: Context, id: Long) =
        onChange(context, id) { deletedMark() }

    private fun onChange(context: Context, id: Long, fields: () -> Map<String, Any?>) {
        try {
            val uid = activeUid(context)
            if (uid != null && !merging) {
                // Firebase keeps this on the phone and sends it when there is internet
                txDocs(uid).document(id.toString()).set(fields())
                    .addOnFailureListener {
                        Log.e(TAG, "Backup of one change failed", it)
                        changeWaiting(context, setOf(id))
                    }
            } else if (merging || box(context).getString(OWNER, null) != null) {
                changeWaiting(context, setOf(id))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Could not back up a change", e)
        }
    }

    // For changes made while the app is closed: Android may stop the app before the upload ends,
    // so it is also uploaded the next time the app opens
    internal fun uploadAgainLater(context: Context, id: Long) {
        if (box(context).getString(OWNER, null) != null) changeWaiting(context, setOf(id))
    }

    fun saveBudget(context: Context, amount: Double, start: Long, end: Long) {
        try {
            val uid = activeUid(context)
            if (uid == null || working) {
                box(context).edit().putBoolean(BUDGET_WAITING, true).apply()
            }
            if (uid == null) return
            userDoc(uid).set(budgetFields(amount, start, end)).addOnFailureListener {
                box(context).edit().putBoolean(BUDGET_WAITING, true).apply()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Could not back up the budget", e)
        }
    }

    private fun budgetFields(amount: Double, start: Long, end: Long): Map<String, Any?> =
        mapOf("budget" to amount, "budgetStart" to start, "budgetEnd" to end)

    // ---- login ----

    private suspend fun googleToken(activity: Activity): String {
        // Made by the google-services.json file
        val idRes = activity.resources.getIdentifier(
            "default_web_client_id", "string", activity.packageName
        )
        if (idRes == 0) throw IllegalStateException("google-services.json has no web client")

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(
                GetSignInWithGoogleOption.Builder(activity.getString(idRes)).build()
            )
            .build()
        val credential = CredentialManager.create(activity)
            .getCredential(activity, request).credential
        if (credential !is CustomCredential) {
            throw IllegalStateException("Unexpected login type")
        }
        return GoogleIdTokenCredential.createFrom(credential.data).idToken
    }

    suspend fun logIn(activity: Activity): LoginResult {
        // Choosing an account can take a while, so do not lock the app meanwhile
        PhotoPick.active = true
        return try {
            val token = googleToken(activity)
            FirebaseAuth.getInstance()
                .signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                .awaitDone()
            refresh(activity)
            LoginResult.Ok
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Login cancelled", e)
            LoginResult.Cancelled
        } catch (e: NoCredentialException) {
            Log.e(TAG, "No account", e)
            LoginResult.Failed("No Google account was found. Add one in your phone's settings, then try again.")
        } catch (e: GetCredentialException) {
            Log.e(TAG, "Login failed", e)
            LoginResult.Failed("Google login did not work. Check your internet and try again.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseNetworkException) {
            LoginResult.Failed("No internet. Connect and try again.")
        } catch (e: Exception) {
            Log.e(TAG, "Login failed", e)
            LoginResult.Failed("Login did not work. ${e.message ?: ""}".trim())
        } finally {
            PhotoPick.active = false
        }
    }

    suspend fun logOut(context: Context) {
        FirebaseAuth.getInstance().signOut()
        refresh(context)
        try {
            CredentialManager.create(context)
                .clearCredentialState(ClearCredentialStateRequest())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not clear the saved login", e)
        }
    }

    // ---- backup ----

    // When the app opens. Shows nothing if it fails, it is tried again next time.
    fun syncQuietly(context: Context) {
        val app = context.applicationContext
        refresh(app)
        if (!loggedIn) return
        scope.launch { sync(app) }
    }

    // full: compare everything. addToThisLogin: the person agreed to mix data of another login.
    suspend fun sync(
        context: Context,
        full: Boolean = false,
        addToThisLogin: Boolean = false
    ): BackupResult {
        val app = context.applicationContext
        // Runs in its own scope, so closing the page does not stop it halfway
        return scope.async {
            oneAtATime.withLock {
                working = true
                try {
                    syncNow(app, full, addToThisLogin)
                } catch (e: Exception) {
                    Log.e(TAG, "Backup failed", e)
                    BackupResult.Failed(reason(e))
                } finally {
                    TransactionStore.onThread { merging = false }
                    working = false
                    refresh(app)
                }
            }
        }.await()
    }

    private fun reason(e: Exception): String = when {
        e is SlowInternet || e is FirebaseNetworkException ->
            "The internet is slow or off. Your data is safe on this phone."
        e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.UNAVAILABLE ->
            "No internet. Your data is safe on this phone."
        e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ->
            "The backup was not allowed (PERMISSION_DENIED)."
        e is FirebaseFirestoreException -> "The backup did not finish (${e.code})."
        else -> "The backup did not finish. Try again."
    }

    private suspend fun syncNow(
        app: Context,
        full: Boolean,
        addToThisLogin: Boolean
    ): BackupResult {
        val uid = currentUid() ?: return BackupResult.NotLoggedIn
        val box = box(app)
        val owner = box.getString(OWNER, null)

        if (owner != uid) {
            val count = TransactionStore.count(app)
            if (owner != null && count > 0 && !addToThisLogin) {
                return BackupResult.OtherAccount(count)
            }
            // A new login on this phone, so start from the beginning
            box.edit().clear().putString(OWNER, uid).apply()
        }

        val everything = full || !box.getBoolean(JOINED, false)
        val lastSeen = box.getLong(LAST_SEEN, 0L)
        TransactionStore.onThread { merging = true }

        // Always from the server, so "no internet" can never look like an empty backup
        val found =
            if (everything) txDocs(uid).get(Source.SERVER).awaitOnline()
            else txDocs(uid)
                .whereGreaterThan("updatedAt", Timestamp(Date((lastSeen - 60_000).coerceAtLeast(0L))))
                .get(Source.SERVER).awaitOnline()
        val settings = userDoc(uid).get(Source.SERVER).awaitOnline()

        val rows = found.documents.mapNotNull { fromCloud(it) }
        val newest = found.documents
            .mapNotNull { it.getTimestamp("updatedAt")?.toDate()?.time }
            .maxOrNull() ?: 0L

        // Nothing else can change the saved list while this part runs
        val uploads = TransactionStore.merge(app) { phone ->
            val waiting = waitingIds(app)
            val plan = planMerge(phone, rows, waiting, everything)
            val work = plan.upload.map { it.id to toCloud(it) } +
                    plan.uploadDeleted.map { it to deletedMark() }
            val tasks = work.chunked(400).map { part ->
                val batch = FirebaseFirestore.getInstance().batch()
                part.forEach { (id, fields) ->
                    batch.set(txDocs(uid).document(id.toString()), fields)
                }
                batch.commit().addOnFailureListener {
                    changeWaiting(app, part.map { p -> p.first }.toSet())
                }
            }
            changeWaiting(app, emptySet(), waiting)
            merging = false
            plan to tasks
        }

        syncBudget(app, uid, settings)

        // With slow internet Firebase finishes the upload later by itself
        withTimeoutOrNull(30_000) { uploads.forEach { it.awaitDone() } }

        box.edit()
            .putBoolean(JOINED, true)
            .putLong(LAST_SEEN, maxOf(lastSeen, newest))
            .putLong(LAST_DONE, System.currentTimeMillis())
            .apply()
        return BackupResult.Done
    }

    private suspend fun syncBudget(app: Context, uid: String, saved: DocumentSnapshot) {
        val box = box(app)
        val prefs = app.dataStore.data.first()
        val mine = prefs[MONTHLY_BUDGET_KEY]
        val theirs = saved.getDouble("budget")

        if (theirs == null || box.getBoolean(BUDGET_WAITING, false)) {
            if (mine == null) return
            userDoc(uid).set(
                budgetFields(mine, prefs[BUDGET_START_KEY] ?: 0L, prefs[BUDGET_END_KEY] ?: 0L)
            )
            box.edit().remove(BUDGET_WAITING).apply()
            return
        }

        val start = saved.getLong("budgetStart") ?: 0L
        val end = saved.getLong("budgetEnd") ?: 0L
        val same = mine == theirs && prefs[BUDGET_START_KEY] == start && prefs[BUDGET_END_KEY] == end
        if (!same) {
            app.dataStore.edit {
                it[MONTHLY_BUDGET_KEY] = theirs
                it[BUDGET_START_KEY] = start
                it[BUDGET_END_KEY] = end
            }
            TransactionStore.tellScreens()
        }
    }

    // ---- delete my data ----

    // Deletes the online backup and the login. Returns an error message, or null when done.
    suspend fun deleteOnline(activity: Activity): String? {
        val uid = currentUid() ?: return null
        return try {
            oneAtATime.withLock {
                val all = txDocs(uid).get(Source.SERVER).awaitOnline().documents
                all.chunked(400).forEach { part ->
                    val batch = FirebaseFirestore.getInstance().batch()
                    part.forEach { batch.delete(it.reference) }
                    withTimeoutOrNull(30_000) {
                        batch.commit().awaitDone()
                        true
                    } ?: throw SlowInternet()
                }
                withTimeoutOrNull(30_000) {
                    userDoc(uid).delete().awaitDone()
                    true
                } ?: throw SlowInternet()
            }
            deleteLogin(activity)
            logOut(activity)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Could not delete the backup", e)
            "Your online backup could not be deleted. Check your internet and try again."
        }
    }

    private suspend fun deleteLogin(activity: Activity) {
        val user = FirebaseAuth.getInstance().currentUser ?: return
        try {
            try {
                user.delete().awaitDone()
            } catch (e: FirebaseAuthRecentLoginRequiredException) {
                // Google asks to log in again before an account is deleted
                PhotoPick.active = true
                val token = googleToken(activity)
                user.reauthenticate(GoogleAuthProvider.getCredential(token, null)).awaitDone()
                user.delete().awaitDone()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The transactions are already gone, only the login itself is left
            Log.e(TAG, "Could not delete the login", e)
            Toast.makeText(
                activity.applicationContext,
                "Your data is deleted, but your login could not be removed. To remove it, log in and delete again.",
                Toast.LENGTH_LONG
            ).show()
        } finally {
            PhotoPick.active = false
        }
    }

    fun forget(context: Context) {
        box(context).edit().clear().apply()
        refresh(context)
    }

    // Firebase keeps its own copy on the phone for times without internet.
    // "Delete my data" removes that copy too.
    suspend fun clearPhoneCopy() {
        try {
            withTimeoutOrNull(10_000) {
                val db = FirebaseFirestore.getInstance()
                db.terminate().awaitDone()
                db.clearPersistence().awaitDone()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Could not clear the copy on the phone", e)
        }
    }
}