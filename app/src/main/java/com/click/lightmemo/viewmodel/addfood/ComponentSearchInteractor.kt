package com.click.lightmemo.viewmodel

import com.click.lightmemo.domain.FoodComponent
import com.click.lightmemo.domain.NutritionReference
import com.click.lightmemo.network.FoodDataCentralClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Shared nutrition-database search for draft-edit and review-result overlays.
 * Only the state slot (`draftDatabaseSearch` vs `databaseSearch`) differs.
 */
internal class ComponentSearchInteractor(
    private val database: FoodDataCentralClient,
    private val uiState: MutableStateFlow<AddFoodUiState>,
    private val scope: CoroutineScope,
    private val apiKey: () -> String,
) {
    private var searchJob: Job? = null
    private var searchVersion = 0L

    fun cancel() {
        searchVersion++
        searchJob?.cancel()
    }

    fun openDraft(component: FoodComponent) {
        // Existing components are opened from their name as a replacement
        // action, matching the recognition-result replacement flow.
        val initialLookupQuery = component.name
        val pinnedReference = component.nutritionReference
        searchJob?.cancel()
        uiState.value = uiState.value.copy(
            draftDatabaseSearch = DatabaseSearchState(
                componentId = component.id,
                query = component.name,
                loading = true,
                replaceComponentName = true,
                initialLookupQuery = initialLookupQuery,
                pinnedReference = pinnedReference,
                allowAiEstimate = component.nutritionReference == null,
                estimatedWeightG = component.estimatedWeightG,
            ),
        )
        search(
            componentId = component.id,
            displayQuery = component.name,
            lookupQuery = initialLookupQuery,
            keepInitialLookupQuery = true,
            pinnedReference = pinnedReference,
            isDraft = true,
        )
    }

    fun openDraftNew() {
        searchJob?.cancel()
        uiState.value = uiState.value.copy(
            draftDatabaseSearch = DatabaseSearchState(
                componentId = NewComponentId,
                query = "",
            ),
        )
    }

    fun searchDraft(componentId: String, query: String) {
        val current = uiState.value.draftDatabaseSearch
        val lookupQuery = resolveLookupQuery(current, componentId, query)
        search(
            componentId = componentId,
            displayQuery = query,
            lookupQuery = lookupQuery,
            keepInitialLookupQuery = false,
            isDraft = true,
        )
    }

    fun closeDraft() {
        cancel()
        uiState.value = uiState.value.copy(draftDatabaseSearch = null)
    }

    fun openReview(component: FoodComponent, replaceComponentName: Boolean = false) {
        // Replacing a component searches with the text shown in the input field.
        // The databaseQuery may be an English normalization used by recognition,
        // but it must not override the user's visible replacement term.
        val initialLookupQuery = if (replaceComponentName) {
            component.name
        } else {
            component.databaseQuery.trim().ifBlank { component.name }
        }
        val pinnedReference = component.nutritionReference.takeIf { replaceComponentName }
        uiState.value = uiState.value.copy(
            databaseSearch = DatabaseSearchState(
                componentId = component.id,
                query = component.name,
                loading = true,
                replaceComponentName = replaceComponentName,
                initialLookupQuery = initialLookupQuery,
                initialCompanionQueries = if (replaceComponentName) emptyList()
                    else listOf(component.chinaDatabaseQuery, component.name),
                pinnedReference = pinnedReference,
                allowAiEstimate = component.nutritionReference == null,
                estimatedWeightG = component.estimatedWeightG,
            ),
        )
        search(
            componentId = component.id,
            displayQuery = component.name,
            lookupQuery = initialLookupQuery,
            keepInitialLookupQuery = true,
            pinnedReference = pinnedReference,
            isDraft = false,
        )
    }

    fun searchReview(componentId: String, query: String) {
        val current = uiState.value.databaseSearch
        val lookupQuery = resolveLookupQuery(current, componentId, query)
        search(
            componentId = componentId,
            displayQuery = query,
            lookupQuery = lookupQuery,
            keepInitialLookupQuery = false,
            pinnedReference = current?.pinnedReference,
            isDraft = false,
        )
    }

    fun closeReview() {
        cancel()
        uiState.value = uiState.value.copy(databaseSearch = null)
    }

    private fun resolveLookupQuery(
        current: DatabaseSearchState?,
        componentId: String,
        query: String,
    ): String {
        val useInitial = current?.componentId == componentId &&
            current.query.trim() == query.trim()
        return if (useInitial) current.initialLookupQuery ?: query else query
    }

    private fun search(
        componentId: String,
        displayQuery: String,
        lookupQuery: String,
        keepInitialLookupQuery: Boolean,
        pinnedReference: NutritionReference? = null,
        isDraft: Boolean,
    ) {
        cancel()
        val version = searchVersion
        val current = if (isDraft) uiState.value.draftDatabaseSearch else uiState.value.databaseSearch
        val companions = current?.takeIf {
            it.componentId == componentId && it.initialLookupQuery == lookupQuery &&
                it.query.trim() == displayQuery.trim()
        }?.initialCompanionQueries.orEmpty()
        val trimmed = lookupQuery.trim()
        if (trimmed.isBlank()) {
            updateSlot(componentId, isDraft) {
                it.copy(
                    query = displayQuery,
                    loading = false,
                    results = emptyList(),
                    error = "请输入食物名称",
                    initialLookupQuery = if (keepInitialLookupQuery) it.initialLookupQuery else null,
                )
            }
            return
        }
        updateSlot(componentId, isDraft) {
            it.copy(
                query = displayQuery,
                loading = true,
                results = listOfNotNull(it.pinnedReference),
                error = null,
                initialLookupQuery = if (keepInitialLookupQuery) it.initialLookupQuery else null,
            )
        }
        searchJob = scope.launch {
            try {
                database.candidateUpdates(
                    query = trimmed,
                    apiKey = apiKey(),
                    limit = 20,
                    chineseQuery = companions.firstOrNull() ?: trimmed,
                    originalName = companions.getOrNull(1).orEmpty(),
                ).collect { update ->
                    if (version != searchVersion) return@collect
                    val results = update.results
                    val orderedResults = pinnedReference?.let { currentReference ->
                        buildList {
                            add(currentReference)
                            addAll(results.filterNot { it.sameDatabaseEntryAs(currentReference) })
                        }
                    } ?: results
                    updateSlot(componentId, isDraft) {
                        it.copy(
                            loading = update.searchingOnline,
                            results = orderedResults,
                            error = if (!update.searchingOnline && results.isEmpty()) "没有找到相近的食物" else null,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (version != searchVersion) return@launch
                updateSlot(componentId, isDraft) {
                    it.copy(loading = false, error = e.message ?: "数据库查询失败")
                }
            }
        }
    }

    private fun NutritionReference.sameDatabaseEntryAs(other: NutritionReference): Boolean {
        return dataType == other.dataType && sourceId == other.sourceId
    }

    private inline fun updateSlot(
        componentId: String,
        isDraft: Boolean,
        transform: (DatabaseSearchState) -> DatabaseSearchState,
    ) {
        val state = uiState.value
        if (isDraft) {
            val current = state.draftDatabaseSearch ?: return
            if (current.componentId == componentId) {
                uiState.value = state.copy(draftDatabaseSearch = transform(current))
            }
        } else {
            val current = state.databaseSearch ?: return
            if (current.componentId == componentId) {
                uiState.value = state.copy(databaseSearch = transform(current))
            }
        }
    }
}
