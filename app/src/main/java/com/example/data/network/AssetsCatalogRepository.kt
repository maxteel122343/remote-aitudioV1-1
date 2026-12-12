package com.example.data.network

import android.content.Context
import com.example.model.CompanyProfile
import com.example.model.JobBoard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

class AssetsCatalogRepository(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var cachedCompanies: List<CompanyProfile>? = null

    @Volatile
    private var cachedBoards: List<JobBoard>? = null

    suspend fun getCompanies(): List<CompanyProfile> = withContext(Dispatchers.IO) {
        cachedCompanies?.let { return@withContext it }
        runCatching {
            val raw = context.assets.open("companies.json").bufferedReader().use { it.readText() }
            json.decodeFromString<List<CompanyProfile>>(raw).also { cachedCompanies = it }
        }.getOrElse { emptyList() }
    }

    suspend fun getJobBoards(): List<JobBoard> = withContext(Dispatchers.IO) {
        cachedBoards?.let { return@withContext it }
        runCatching {
            val raw = context.assets.open("job_boards.json").bufferedReader().use { it.readText() }
            json.decodeFromString<List<JobBoard>>(raw).also { cachedBoards = it }
        }.getOrElse { emptyList() }
    }

    suspend fun findCompanyBySlugOrName(slug: String?, name: String): CompanyProfile? {
        val companies = getCompanies()
        if (!slug.isNullOrBlank()) {
            companies.firstOrNull { it.slug.equals(slug, ignoreCase = true) }?.let { return it }
        }
        val norm = name.trim().lowercase()
        return companies.firstOrNull { it.name.trim().lowercase() == norm }
            ?: companies.firstOrNull { norm.isNotBlank() && it.name.trim().lowercase().contains(norm) }
    }
}
