package com.example.safepath_test1.session

data class SessionStartRequest(
    val routeId: String,
    val guardianIds: List<String>,
    val endPassword: String,
    val useBiometric: Boolean = false,
) {
    fun validationError(): String? = when {
        routeId.isBlank() -> "경로를 선택해 주세요."
        guardianIds.isEmpty() || guardianIds.any(String::isBlank) -> "수락된 보호자를 한 명 이상 선택해 주세요."
        guardianIds.distinct().size != guardianIds.size -> "보호자가 중복 선택됐어요."
        !useBiometric && !endPassword.matches(Regex("[0-9]{4}")) -> "종료 비밀번호는 숫자 4자리입니다."
        else -> null
    }
    override fun toString() = "SessionStartRequest(routeId=$routeId, guardianCount=${guardianIds.size}, endPassword=[REDACTED])"
}
