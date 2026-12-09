package com.ecosoft.app.ui.profile

import androidx.lifecycle.ViewModel
import com.ecosoft.app.domain.repository.AuthRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import androidx.lifecycle.viewModelScope
import com.ecosoft.app.core.session.SessionManager
import com.ecosoft.app.domain.model.User
import com.ecosoft.app.domain.repository.NotificationsRepository
import com.ecosoft.app.domain.usecase.LogoutUseCase
import com.ecosoft.app.domain.repository.ReportsQueryRepository
import com.ecosoft.app.domain.model.ReportStatus
import com.ecosoft.app.domain.model.UserRole
import com.ecosoft.app.core.network.RewardsApi
import com.ecosoft.app.data.push.PushRegistrar
import com.ecosoft.app.data.push.PushTokenStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.async

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val sessionManager: SessionManager,
    private val logoutUseCase: LogoutUseCase,
    private val authRepository: AuthRepository,
    notificationsRepository: NotificationsRepository,
    private val reports: ReportsQueryRepository,
    private val rewards: RewardsApi,
    private val pushRegistrar: PushRegistrar,
    pushTokenStore: PushTokenStore,
) : ViewModel() {

    val user: StateFlow<User?> = sessionManager.currentUser
    val pushEnabled = pushTokenStore.enabled.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    data class Impact(val sent: Int, val resolved: Int, val points: Int?)
    private val _impact = MutableStateFlow<Impact?>(null)
    val impact = _impact.asStateFlow()

    fun refreshImpact() {
        val owner = user.value?.takeIf { it.role == UserRole.CITIZEN } ?: return
        viewModelScope.launch {
            val sent = async { runCatching { reports.myReports(1, 1).total }.getOrNull() }
            val resolved = async { runCatching { reports.myReports(1, 1, ReportStatus.RESOLVED).total }.getOrNull() }
            val points = async { runCatching { rewards.wallet().body()?.balance }.getOrNull() }
            val total = sent.await()
            val closed = resolved.await()
            if (user.value?.id == owner.id && total != null && closed != null) {
                _impact.value = Impact(total, closed, points.await())
            }
        }
    }

    fun setPushEnabled(value: Boolean) {
        viewModelScope.launch { pushRegistrar.setEnabled(value) }
    }

    /** D8: unread badge for the Notificaciones row (silent when offline). */
    val unreadCount: StateFlow<Int> = kotlinx.coroutines.flow.flow {
        while (true) {
            emit(runCatching { notificationsRepository.unreadCount() }.getOrDefault(0))
            kotlinx.coroutines.delay(60_000)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val _deleting = MutableStateFlow(false)
    val deleting: StateFlow<Boolean> = _deleting.asStateFlow()

    private val _deleteError = MutableStateFlow<String?>(null)
    val deleteError: StateFlow<String?> = _deleteError.asStateFlow()

    fun logout() {
        viewModelScope.launch { logoutUseCase() }
    }

    fun deleteAccount() {
        if (_deleting.value) return
        _deleting.value = true
        _deleteError.value = null
        viewModelScope.launch {
            runCatching { authRepository.deleteAccount() }
                .onFailure { error ->
                    _deleteError.value = error.message ?: "No pudimos eliminar la cuenta."
                }
            _deleting.value = false
        }
    }

    fun clearDeleteError() {
        _deleteError.value = null
    }
}
