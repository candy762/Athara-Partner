package soc.athara.app.shared.authentication.ui

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import soc.athara.app.shared.authentication.Authentication
import soc.athara.app.shared.authentication.R
import soc.athara.app.core.identityapi.AccountDetails
import soc.athara.app.core.identityapi.AccountType
import soc.athara.app.core.identityapi.AuthError
import soc.athara.app.core.identityapi.AuthRepository
import soc.athara.app.core.identityapi.AuthResult
import soc.athara.app.shared.authentication.domain.Countries
import soc.athara.app.shared.authentication.domain.Country
import soc.athara.app.core.identityapi.SocialAccount
import soc.athara.app.core.identityapi.SocialProvider
import soc.athara.app.shared.authentication.domain.Validators
import soc.athara.app.shared.authentication.domain.Validators.Problem

internal enum class AuthMode { SIGN_IN, SIGN_UP, FORGOT_PASSWORD }

internal data class AuthUiState(
    val mode: AuthMode = AuthMode.SIGN_IN,
    val accountType: AccountType = AccountType.current,
    
    val name: String = "",
    val firstName: String = "",
    val surname: String = "",
    val username: String = "",
    val email: String = "",
    
    val birthMonth: String = "",
    val birthDay: String = "",
    val birthYear: String = "",
    
    val loginId: String = "",
    val country: Country = Countries.DEFAULT,
    
    val mobile: String = "",
    val password: String = "",
    val confirmPassword: String = "",
    
    val industry: String = "",
    val phone: String = "",
    val registrationId: String = "",
    @param:StringRes val nameError: Int? = null,
    @param:StringRes val usernameError: Int? = null,
    @param:StringRes val emailError: Int? = null,
    @param:StringRes val birthdayError: Int? = null,
    
    @param:StringRes val identifierError: Int? = null,
    @param:StringRes val passwordError: Int? = null,
    @param:StringRes val confirmError: Int? = null,
    @param:StringRes val industryError: Int? = null,
    @param:StringRes val phoneError: Int? = null,
    
    @param:StringRes val formError: Int? = null,
    
    @param:StringRes val info: Int? = null,
    val isLoading: Boolean = false,
    val signedIn: Boolean = false,
    
    val socialAccount: SocialAccount? = null,
) {
    
    val identifier: String
        
        get() = Validators.toE164(if (isPersonalSignUp) Countries.DEFAULT else country, mobile)

    
    val isPersonalSignUp: Boolean
        get() = mode == AuthMode.SIGN_UP && accountType.personalProfile && socialAccount == null

    val displayName: String
        get() = if (accountType.personalProfile) {
            listOf(firstName, surname).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
        } else name.trim()

    
    fun carryIdentifier(mode: AuthMode, info: Int? = null) = AuthUiState(
        mode = mode, accountType = accountType,
        country = country, mobile = mobile, loginId = loginId, info = info,
    )
}

internal class AuthViewModel(
    private val repository: AuthRepository,
    initial: AuthUiState = AuthUiState(),
) : ViewModel() {

    private val _state = MutableStateFlow(initial)
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    fun setMode(mode: AuthMode, info: Int? = null) = _state.update {
        
        it.carryIdentifier(mode, info)
    }

    

    
    
    private val liveJobs = mutableMapOf<String, Job>()

    private fun live(key: String, block: suspend () -> Unit) {
        liveJobs[key]?.cancel()
        liveJobs[key] = viewModelScope.launch { delay(LIVE_DELAY_MS); block() }
    }

    private fun isSignUp() = _state.value.mode == AuthMode.SIGN_UP

    private fun textRes(p: Problem): Int = when (p) {
        Problem.MARKUP -> R.string.authentication_error_text_markup
        Problem.TOO_LONG -> R.string.authentication_error_text_too_long
        else -> R.string.authentication_error_invalid_input
    }

    private fun nameLive(s: AuthUiState): Int? {
        val parts = if (s.isPersonalSignUp) listOf(s.firstName, s.surname, s.displayName) else listOf(s.name)
        for (part in parts) if (part.isNotBlank()) Validators.name(part)?.let { return textRes(it) }
        return null
    }

    private fun liveName() = live("name") { _state.update { it.copy(nameError = nameLive(it)) } }

    private fun liveBirthday() = live("birthday") {
        _state.update {
            if (it.birthMonth.isBlank() || it.birthDay.isBlank() || it.birthYear.length < 4) it.copy(birthdayError = null)
            else it.copy(birthdayError = when (Validators.birthday(it.birthMonth, it.birthDay, it.birthYear)) {
                null -> null
                Problem.UNDERAGE -> R.string.authentication_error_birthday_underage
                else -> R.string.authentication_error_birthday_invalid
            })
        }
    }

    private fun livePasswords() = live("password") {
        _state.update {
            val weak = if (it.mode != AuthMode.SIGN_IN && it.password.isNotEmpty())
                Validators.newPassword(it.password)?.let { R.string.authentication_error_password_weak } else null
            val mismatch = if (it.mode != AuthMode.SIGN_IN && weak == null && it.confirmPassword.isNotEmpty() &&
                it.password != it.confirmPassword) R.string.authentication_error_password_mismatch else null
            it.copy(passwordError = weak, confirmError = mismatch)
        }
    }

    fun onName(v: String) { _state.update { it.copy(name = v, nameError = null, formError = null) }; if (isSignUp()) liveName() }
    fun onFirstName(v: String) { _state.update { it.copy(firstName = v, nameError = null, formError = null) }; if (isSignUp()) liveName() }
    fun onSurname(v: String) { _state.update { it.copy(surname = v, formError = null) }; if (isSignUp()) liveName() }
    fun onUsername(v: String) {
        _state.update { it.copy(username = v.filterNot { c -> c.isWhitespace() }, usernameError = null, formError = null) }
        if (!isSignUp()) return
        live("username") {
            val value = _state.value.username
            if (value.isBlank()) return@live
            val error = if (Validators.username(value) != null) R.string.authentication_error_username_invalid
            else if (repository.checkAvailable("username", value.lowercase()) == false) R.string.authentication_error_username_taken
            else null
            _state.update { if (it.username == value) it.copy(usernameError = error) else it }
        }
    }
    fun onEmail(v: String) {
        _state.update { it.copy(email = v.filterNot { c -> c.isWhitespace() }, emailError = null, formError = null) }
        if (!isSignUp()) return
        live("email") {
            val value = _state.value.email
            if (value.isBlank()) return@live
            val error = if (Validators.email(value) != null) R.string.authentication_error_email_invalid
            else if (repository.checkAvailable("email", value.lowercase()) == false) R.string.authentication_error_email_taken
            else null
            _state.update { if (it.email == value) it.copy(emailError = error) else it }
        }
    }
    fun onLoginId(v: String) = _state.update { it.copy(loginId = v, identifierError = null, formError = null, info = null) }
    fun onCountry(c: Country) { _state.update { it.copy(country = c, identifierError = null, formError = null, info = null) }; liveMobile() }
    fun onMobile(v: String) {
        _state.update {
            val cleaned = if (it.isPersonalSignUp) Validators.cleanPhMobile(v) else v.filter { c -> c.isDigit() || c in "+ -()" }
            it.copy(mobile = cleaned, identifierError = null, formError = null, info = null)
        }
        liveMobile()
    }

    private fun liveMobile() {
        if (!isSignUp()) return
        live("mobile") {
            val s = _state.value
            if (s.mobile.isBlank()) return@live
            val country = if (s.isPersonalSignUp) Countries.DEFAULT else s.country
            val error = if (Validators.mobile(country, s.mobile) != null) {
                if (s.isPersonalSignUp) R.string.authentication_error_mobile_invalid_ph else R.string.authentication_error_mobile_invalid
            } else if (repository.checkAvailable("identifier", s.identifier) == false) R.string.authentication_error_identifier_taken
            else null
            _state.update { if (it.mobile == s.mobile) it.copy(identifierError = error) else it }
        }
    }

    fun onBirthMonth(v: String) {
        _state.update { it.copy(birthMonth = v.filter(Char::isDigit).take(2), birthdayError = null, formError = null) }
        liveBirthday()
    }
    fun onBirthDay(v: String) {
        _state.update { it.copy(birthDay = v.filter(Char::isDigit).take(2), birthdayError = null, formError = null) }
        liveBirthday()
    }
    fun onBirthYear(v: String) {
        _state.update { it.copy(birthYear = v.filter(Char::isDigit).take(4), birthdayError = null, formError = null) }
        liveBirthday()
    }
    
    fun onBirthDate(month: Int, day: Int, year: Int) {
        _state.update {
            it.copy(
                birthMonth = "%02d".format(month), birthDay = "%02d".format(day), birthYear = "%04d".format(year),
                birthdayError = null, formError = null,
            )
        }
        liveBirthday()
    }

    
    val birthdayActions = BirthdayActions(
        onMonth = ::onBirthMonth,
        onDay = ::onBirthDay,
        onYear = ::onBirthYear,
        onDate = ::onBirthDate,
    )
    fun onPassword(v: String) { _state.update { it.copy(password = v, passwordError = null, formError = null) }; livePasswords() }
    fun onIndustry(v: String) {
        _state.update { it.copy(industry = v, industryError = null, formError = null) }
        if (isSignUp()) live("industry") {
            val value = _state.value.industry
            if (value.isNotBlank()) Validators.text(value)?.let { p ->
                _state.update { if (it.industry == value) it.copy(industryError = textRes(p)) else it }
            }
        }
    }
    fun onPhone(v: String) {
        _state.update { it.copy(phone = v, phoneError = null, formError = null) }
        if (isSignUp()) live("phone") {
            val value = _state.value.phone
            if (value.isNotBlank() && Validators.phone(value) != null)
                _state.update { if (it.phone == value) it.copy(phoneError = R.string.authentication_error_phone_invalid) else it }
        }
    }
    fun onRegistrationId(v: String) = _state.update { it.copy(registrationId = v, formError = null) }
    fun onConfirm(v: String) { _state.update { it.copy(confirmPassword = v, confirmError = null, formError = null) }; livePasswords() }

    fun submit() {
        val s = _state.value
        if (s.isLoading || !validate(s)) return
        _state.update { it.copy(isLoading = true, formError = null, info = null) }
        viewModelScope.launch {
            val result = when (s.mode) {
                AuthMode.SIGN_IN -> repository.signIn(Validators.loginKey(s.country, s.loginId), s.password)
                AuthMode.SIGN_UP ->
                    if (s.isPersonalSignUp) repository.signUp(
                        name = Validators.sanitize(s.displayName),
                        identifier = if (s.mobile.isBlank()) null else s.identifier,
                        password = s.password,
                        accountType = s.accountType,
                        username = s.username.trim(),
                        email = s.email.trim().ifBlank { null },
                        birthday = Validators.birthdayIso(s.birthMonth, s.birthDay, s.birthYear),
                    ) else repository.signUp(
                        Validators.sanitize(s.displayName), s.identifier, s.password, s.accountType,
                        if (s.accountType.hasDetails) AccountDetails(s.industry, s.phone, s.registrationId) else AccountDetails(),
                    )
                AuthMode.FORGOT_PASSWORD -> repository.resetPassword(Validators.loginKey(s.country, s.loginId), s.password)
            }
            handle(result, s.mode)
        }
    }

    
    val socialActions = SocialActions(
        onAccount = ::onSocialAccount,
        onApple = ::continueWithApple,
        onError = ::onSocialError,
        onCancel = ::cancelSocial,
        onSubmit = ::submitSocial,
    )

    



    fun onSocialAccount(account: SocialAccount) {
        if (_state.value.isLoading) return
        _state.update { it.copy(isLoading = true, formError = null, info = null) }
        viewModelScope.launch {
            val result = repository.continueWithSocial(account)
            if (result is AuthResult.Failure && result.error == AuthError.ACCOUNT_NOT_FOUND) {
                _state.update { it.copy(isLoading = false, socialAccount = account, identifierError = null) }
            } else {
                handle(result, AuthMode.SIGN_UP)
            }
        }
    }

    
    val loginSocialActions = SocialActions(
        onAccount = ::signInWithSocialAccount,
        onError = ::onSocialError,
    )

    
    fun signInWithSocialAccount(account: SocialAccount) {
        if (_state.value.isLoading) return
        _state.update { it.copy(isLoading = true, formError = null, info = null) }
        viewModelScope.launch {
            val result = repository.continueWithSocial(account)
            if (result is AuthResult.Failure && result.error == AuthError.ACCOUNT_NOT_FOUND) {
                _state.update {
                    it.copy(isLoading = false, formError = R.string.authentication_error_social_not_registered)
                }
            } else {
                handle(result, AuthMode.SIGN_IN)
            }
        }
    }

    
    fun continueWithApple() = onSocialAccount(
        SocialAccount(SocialProvider.APPLE, subject = "demo.apple", email = null, displayName = "Demo Apple User")
    )

    fun onSocialError(@StringRes message: Int?) =
        _state.update { it.copy(isLoading = false, formError = message) }

    
    fun cancelSocial() = _state.update {
        it.copy(socialAccount = null, mobile = "", identifierError = null, formError = null)
    }

    
    fun submitSocial() {
        val s = _state.value
        val account = s.socialAccount ?: return
        if (s.isLoading) return
        val problem = Validators.mobile(s.country, s.mobile)
        if (problem != null) {
            _state.update {
                it.copy(
                    identifierError = if (problem == Problem.REQUIRED) R.string.authentication_error_mobile_required
                    else R.string.authentication_error_mobile_invalid,
                )
            }
            return
        }
        _state.update { it.copy(isLoading = true, formError = null, info = null) }
        viewModelScope.launch {
            handle(repository.signUpWithSocial(account, s.identifier, s.accountType), AuthMode.SIGN_UP)
        }
    }

    fun signInWithSocial(provider: SocialProvider) {
        if (_state.value.isLoading) return
        _state.update { it.copy(isLoading = true, formError = null, info = null) }
        viewModelScope.launch { handle(repository.signInWithSocial(provider), AuthMode.SIGN_IN) }
    }

    private fun handle(result: AuthResult, mode: AuthMode) {
        when (result) {
            is AuthResult.Success ->
                if (mode == AuthMode.FORGOT_PASSWORD) {
                    _state.update { it.carryIdentifier(AuthMode.SIGN_IN, R.string.authentication_message_password_reset) }
                } else {
                    _state.update { it.copy(isLoading = false, signedIn = true) }
                }
            is AuthResult.Failure ->
                _state.update {
                    when (result.error) {
                        AuthError.USERNAME_TAKEN -> return@update it.copy(
                            isLoading = false, usernameError = R.string.authentication_error_username_taken,
                        )
                        AuthError.EMAIL_TAKEN -> return@update it.copy(
                            isLoading = false, emailError = R.string.authentication_error_email_taken,
                        )
                        AuthError.INVALID_INPUT -> return@update fromServer(it, result.fieldCodes)
                        else -> Unit
                    }
                    it.copy(
                        isLoading = false,
                        formError = result.error.toMessage(),
                    )
                }
        }
    }

    private fun validate(s: AuthUiState): Boolean {
        val personal = s.isPersonalSignUp
        val nameErr = when {
            s.mode != AuthMode.SIGN_UP -> null
            personal -> Validators.name(s.firstName)?.let {
                if (it == Problem.REQUIRED) R.string.authentication_error_first_name_required else textRes(it)
            } ?: nameLive(s)
            else -> Validators.name(s.name)?.let {
                if (it == Problem.REQUIRED) R.string.authentication_error_name_required else textRes(it)
            }
        }
        val usernameErr = if (personal) Validators.username(s.username)?.let {
            if (it == Problem.REQUIRED) R.string.authentication_error_username_required
            else R.string.authentication_error_username_invalid
        } else null
        val birthdayErr = if (personal) Validators.birthday(s.birthMonth, s.birthDay, s.birthYear)?.let {
            when (it) {
                Problem.REQUIRED -> R.string.authentication_error_birthday_required
                Problem.UNDERAGE -> R.string.authentication_error_birthday_underage
                else -> R.string.authentication_error_birthday_invalid
            }
        } else null
        
        val emailErr = if (personal && s.email.isNotBlank()) {
            Validators.email(s.email)?.let { R.string.authentication_error_email_invalid }
        } else null
        val identifierErr = when {
            s.mode != AuthMode.SIGN_UP -> if (s.loginId.isBlank()) R.string.authentication_error_login_required else null
            personal && s.mobile.isBlank() -> null
            personal -> Validators.mobile(Countries.DEFAULT, s.mobile)?.let { R.string.authentication_error_mobile_invalid_ph }
            else -> Validators.mobile(s.country, s.mobile)?.let {
                if (it == Problem.REQUIRED) R.string.authentication_error_mobile_required
                else R.string.authentication_error_mobile_invalid
            }
        }
        
        val passErr = when (s.mode) {
            AuthMode.SIGN_IN -> Validators.existingPassword(s.password)
            else -> Validators.newPassword(s.password)
        }?.let {
            if (it == Problem.REQUIRED) R.string.authentication_error_password_required
            else R.string.authentication_error_password_weak
        }
        val confirmErr = if (s.mode != AuthMode.SIGN_IN && passErr == null && s.password != s.confirmPassword)
            R.string.authentication_error_password_mismatch else null

        val details = s.mode == AuthMode.SIGN_UP && s.accountType.hasDetails
        val industryErr = if (details) Validators.required(s.industry)?.let {
            if (it == Problem.REQUIRED) R.string.authentication_error_industry_required else textRes(it)
        } else null
        val phoneErr = if (details) Validators.phone(s.phone)?.let {
            if (it == Problem.REQUIRED) R.string.authentication_error_phone_required
            else R.string.authentication_error_phone_invalid
        } else null

        _state.update {
            it.copy(
                nameError = nameErr, usernameError = usernameErr, emailError = emailErr, birthdayError = birthdayErr,
                identifierError = identifierErr, passwordError = passErr, confirmError = confirmErr,
                industryError = industryErr, phoneError = phoneErr,
            )
        }
        return nameErr == null && usernameErr == null && birthdayErr == null && emailErr == null && identifierErr == null && passErr == null && confirmErr == null &&
            industryErr == null && phoneErr == null
    }

    
    private fun fromServer(s: AuthUiState, codes: Map<String, String>): AuthUiState {
        fun res(@Suppress("UNUSED_PARAMETER") field: String, code: String?, invalid: Int, required: Int): Int? = if (code == null) null else when (code) {
            "REQUIRED" -> required
            "MARKUP" -> R.string.authentication_error_text_markup
            "TOO_LONG" -> R.string.authentication_error_text_too_long
            "WEAK" -> R.string.authentication_error_password_weak
            "UNDERAGE" -> R.string.authentication_error_birthday_underage
            else -> invalid
        }
        val next = s.copy(
            isLoading = false,
            nameError = res("name", codes["name"], R.string.authentication_error_name_required, R.string.authentication_error_name_required),
            usernameError = res("username", codes["username"], R.string.authentication_error_username_invalid, R.string.authentication_error_username_required),
            emailError = res("email", codes["email"], R.string.authentication_error_email_invalid, R.string.authentication_error_email_invalid),
            birthdayError = res("birthday", codes["birthday"], R.string.authentication_error_birthday_invalid, R.string.authentication_error_birthday_required),
            identifierError = res("identifier", codes["identifier"], R.string.authentication_error_mobile_invalid, R.string.authentication_error_mobile_required),
            passwordError = res("password", codes["password"] ?: codes["newPassword"], R.string.authentication_error_password_weak, R.string.authentication_error_password_required),
            industryError = res("industry", codes["industry"], R.string.authentication_error_industry_required, R.string.authentication_error_industry_required),
            phoneError = res("phone", codes["phone"], R.string.authentication_error_phone_invalid, R.string.authentication_error_phone_required),
        )
        val shown = next.nameError != null || next.usernameError != null || next.emailError != null || next.birthdayError != null ||
            next.identifierError != null || next.passwordError != null || next.industryError != null || next.phoneError != null
        return if (shown) next else next.copy(formError = R.string.authentication_error_invalid_input)
    }

    private fun AuthError.toMessage(): Int = when (this) {
        AuthError.INVALID_CREDENTIALS -> R.string.authentication_error_invalid_credentials
        AuthError.IDENTIFIER_TAKEN -> R.string.authentication_error_identifier_taken
        AuthError.USERNAME_TAKEN -> R.string.authentication_error_username_taken
        AuthError.EMAIL_TAKEN -> R.string.authentication_error_email_taken
        AuthError.ACCOUNT_NOT_FOUND -> R.string.authentication_error_account_not_found
        AuthError.NETWORK -> R.string.authentication_error_network
        AuthError.VERIFICATION_REQUIRED -> R.string.authentication_error_verification_required
        AuthError.INVALID_INPUT -> R.string.authentication_error_invalid_input
        AuthError.UNKNOWN -> R.string.authentication_error_unknown
    }

    companion object {
        private const val LIVE_DELAY_MS = 500L

        
        val Factory = factory(AuthMode.SIGN_IN, AccountType.current)

        
        fun factory(initialMode: AuthMode, accountType: AccountType) = viewModelFactory {
            initializer {
                AuthViewModel(
                    Authentication.repository(this[APPLICATION_KEY]!!),
                    AuthUiState(mode = initialMode, accountType = accountType),
                )
            }
        }
    }
}