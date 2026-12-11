package domain.model.identity

data class ProjectId(val value: String) {
    init {
        require(value.isNotBlank()) {
            "ProjectId cannot be blank."
        }
    }
}