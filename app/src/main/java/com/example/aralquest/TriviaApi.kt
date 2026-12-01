package com.example.aralquest

import android.os.SystemClock
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.util.Locale

data class Category(val id: Int, val name: String, val icon: String)
data class Question(val text: String, val correct: String, val options: List<String>, val type: String)

object TriviaApi {
    val questionCounts = listOf(5, 10, 15, 20, 25, 30)

    val categories = listOf(
        Category(9, "General Knowledge", "🌐"),
        Category(17, "Science", "🧪"),
        Category(23, "History", "🏛"),
        Category(22, "Geography", "📍"),
        Category(21, "Sports", "🏆"),
        Category(11, "Entertainment", "🎬"),
        Category(18, "Technology", "💻"),
        Category(25, "Arts & Culture", "🎨")
    )

    private class InsufficientQuestions : Exception()
    private var lastRequestMs: Long? = null

    fun fetch(category: Category, difficulty: String, type: String, amount: Int): List<Question> {
        require(amount in questionCounts) { "Select 5, 10, 15, 20, 25, or 30 questions." }
        require(difficulty in listOf("easy", "medium", "hard"))
        require(type in listOf("multiple", "boolean", "identification"))
        try {
            if (type != "identification") {
                val result = request(category, difficulty, type, amount)
                if (result.size != amount) throw InsufficientQuestions()
                return result
            }

            // OpenTDB supplies multiple-choice and true/false. Identification is
            // derived from suitable multiple-choice questions, without answer options.
            val poolSize = (amount * 2).coerceAtMost(50)
            val pool = try {
                request(category, difficulty, "multiple", poolSize)
            } catch (_: InsufficientQuestions) {
                request(category, difficulty, "multiple", amount)
            }
            val usable = pool.filter { suitableForIdentification(it) }
                .distinctBy { it.text }
                .take(amount)
                .map { it.copy(options = emptyList(), type = "identification") }
            if (usable.size < amount) {
                error("Only ${usable.size} suitable identification questions were returned. Try fewer questions or another difficulty/category.")
            }
            return usable
        } catch (_: InsufficientQuestions) {
            error("Not enough questions available for these settings. Choose fewer questions, another difficulty, or another quiz type.")
        }
    }

    @Synchronized
    private fun request(category: Category, difficulty: String, apiType: String, amount: Int): List<Question> {
        // OpenTDB enforces a request interval. Sleep only on the background worker.
        lastRequestMs?.let {
            val wait = 5100L - (SystemClock.elapsedRealtime() - it)
            if (wait > 0) Thread.sleep(wait)
        }
        lastRequestMs = SystemClock.elapsedRealtime()
        val url = "https://opentdb.com/api.php?amount=$amount&category=${category.id}&difficulty=$difficulty&type=$apiType&encode=base64"
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 12000
        connection.readTimeout = 12000
        connection.requestMethod = "GET"
        try {
            if (connection.responseCode != 200) error("Question service unavailable (HTTP ${connection.responseCode}). Try again later.")
            val response = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            when (response.getInt("response_code")) {
                0 -> Unit
                1 -> throw InsufficientQuestions()
                5 -> error("Too many requests. Please wait a few seconds before trying again.")
                else -> error("The quiz service could not return questions. Please try again.")
            }
            val results = response.getJSONArray("results")
            return (0 until results.length()).map { i ->
                val item = results.getJSONObject(i)
                val correct = decode(item.getString("correct_answer"))
                val wrong = item.getJSONArray("incorrect_answers")
                val qType = decode(item.getString("type"))
                val choices = if (qType == "boolean") listOf("True", "False")
                    else ((0 until wrong.length()).map { decode(wrong.getString(it)) } + correct).shuffled()
                Question(decode(item.getString("question")), correct, choices, qType)
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun suitableForIdentification(question: Question): Boolean {
        val wording = question.text.lowercase(Locale.ROOT)
        val answer = question.correct.trim().lowercase(Locale.ROOT)
        val referencesChoices = listOf("of the following", "of these", "of those", "listed below",
            "following option", "following choice", "following statement", "among these", "from the list",
            "which option", "which choice", "which statement", "select the", "choose the")
        return question.type == "multiple" && question.correct.isNotBlank() && question.correct.length <= 120 &&
            referencesChoices.none { wording.contains(it) } &&
            !answer.contains("of the above") && !answer.contains("of the following") &&
            !answer.contains("both a and b")
    }

    fun isCorrect(question: Question, answer: String?): Boolean {
        if (answer.isNullOrBlank()) return false
        return if (question.type == "identification") normalized(answer) == normalized(question.correct)
        else answer == question.correct
    }

    private fun normalized(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFKC).trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

    private fun decode(value: String): String =
        String(Base64.decode(value, Base64.DEFAULT), Charsets.UTF_8)
}
