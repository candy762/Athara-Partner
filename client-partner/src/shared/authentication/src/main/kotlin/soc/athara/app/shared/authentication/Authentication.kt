package soc.athara.app.shared.authentication

import android.content.Context
import soc.athara.app.shared.authentication.data.PhoneProofStore
import soc.athara.app.shared.authentication.data.RemoteAuthRepository
import soc.athara.app.core.identityapi.AuthRepository
import soc.athara.app.core.identityapi.Identity








object Authentication {
    private val proofs = PhoneProofStore()

    @Volatile
    private var repository: AuthRepository? = null

    
    fun init() {
        Identity.provide { context -> repository(context) }
    }

    fun repository(context: Context): AuthRepository =
        repository ?: synchronized(this) {
            repository ?: RemoteAuthRepository.create(context.applicationContext, proofs).also { repository = it }
        }

    
    fun install(repository: AuthRepository) {
        this.repository = repository
    }
}
