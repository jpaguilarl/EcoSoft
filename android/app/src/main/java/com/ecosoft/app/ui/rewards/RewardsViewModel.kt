package com.ecosoft.app.ui.rewards

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosoft.app.core.network.RedeemReward
import com.ecosoft.app.core.network.ReviewReward
import com.ecosoft.app.core.network.RewardProduct
import com.ecosoft.app.core.network.RewardRedemption
import com.ecosoft.app.core.network.RewardWallet
import com.ecosoft.app.core.network.RewardsApi
import com.ecosoft.app.data.auth.AuthRepositoryImpl
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.Response

data class RewardsUiState(
    val wallet: RewardWallet? = null,
    val requests: List<RewardRedemption>? = null,
    val working: Boolean = false,
    val verified: Boolean? = null,
    val message: String? = null,
)

@HiltViewModel
class RewardsViewModel @Inject constructor(private val api: RewardsApi) : ViewModel() {
    private val _state = MutableStateFlow(RewardsUiState())
    val state = _state.asStateFlow()
    private val redemptionIds = mutableMapOf<String, String>()

    fun load(municipal: Boolean) = run { refresh(municipal) }

    fun redeem(product: RewardProduct) = run {
        val requestId = redemptionIds.getOrPut(product.id) { UUID.randomUUID().toString() }
        val receipt = api.redeem(RedeemReward(product.id, requestId)).required()
        redemptionIds.remove(product.id)
        _state.update { it.copy(message = "Solicitud registrada. Referencia ${receipt.id.take(8).uppercase()}.") }
        refresh(municipal = false)
    }

    fun review(id: String, status: String) = run {
        api.review(id, ReviewReward(status)).ensureSuccessful()
        refresh(municipal = true)
    }

    fun loadVerification(id: String) = run {
        val status = api.verificationStatus(id).required()
        _state.update { it.copy(verified = status.verified) }
    }

    fun verify(id: String) = run {
        val result = api.verify(id).required()
        _state.update {
            it.copy(verified = true, message = if (result.awarded) "Se acreditaron 10 ecopuntos." else "Este reporte ya fue acreditado.")
        }
    }

    private suspend fun refresh(municipal: Boolean) {
        if (municipal) {
            val requests = api.requests().required()
            _state.update { it.copy(requests = requests) }
        } else {
            val wallet = api.wallet().required()
            _state.update { it.copy(wallet = wallet) }
        }
    }

    private fun run(action: suspend () -> Unit) {
        if (_state.value.working) return
        _state.update { it.copy(working = true, message = null) }
        viewModelScope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                _state.update { it.copy(message = "No pudimos conectar con EcoSoft. Intenta de nuevo.") }
            } catch (error: Exception) {
                _state.update { it.copy(message = error.message ?: "No se pudo completar la operación.") }
            } finally {
                _state.update { it.copy(working = false) }
            }
        }
    }

    private fun <T : Any> Response<T>.required(): T {
        ensureSuccessful()
        return body() ?: error("EcoSoft devolvió una respuesta vacía.")
    }

    private fun Response<*>.ensureSuccessful() {
        if (isSuccessful) return
        if (code() == 404) error("El servidor publicado todavía no tiene habilitadas las bonificaciones.")
        throw AuthRepositoryImpl.toDomainError(this)
    }
}
