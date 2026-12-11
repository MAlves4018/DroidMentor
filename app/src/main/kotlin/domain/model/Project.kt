package domain.model

import domain.model.identity.ProjectId

/**
 * Represents a project used to organize related conversations.
 */
data class Project(
    val id: ProjectId,
    val name: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
) {
    init {
        require(name.isNotBlank()) {
            "Project name cannot be blank."
        }
    }
}