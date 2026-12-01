package com.example.aralquest

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.ImageView
import android.widget.EditText
import android.text.Editable
import android.text.TextWatcher
import android.text.InputFilter
import android.text.InputType
import android.view.inputmethod.InputMethodManager
import android.view.WindowManager
import android.text.method.PasswordTransformationMethod
import android.util.Patterns
import android.widget.Toast
import android.os.CountDownTimer
import android.os.SystemClock
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {
    private lateinit var db: HistoryDb
    private lateinit var accounts: AccountStore
    private var user: UserAccount? = null
    private var authBusy = false
    private val executor = Executors.newSingleThreadExecutor()
    private var timer: CountDownTimer? = null
    private var screen = "home"
    private var category = TriviaApi.categories.first()
    private var difficulty = "medium"
    private var type = "multiple"
    private var questionCount = 10
    private var timerEnabled = true
    private var quizTimed = true
    private var questions = emptyList<Question>()
    private var index = 0
    private var answers = mutableListOf<String?>()
    private var remainingMs = LongArray(0)
    private var spentMs = LongArray(0)
    private var questionStarted = 0L
    private var clockRunning = false
    private var quizFinished = false
    private var requestId = 0
    private var fetching = false
    private var latest: Attempt? = null
    private var detailBack = "history"
    private var historyFilter = "All"
    private var trendQuestionCount: Int? = null
    private var trendCategory: String? = null
    private val splashHandler = Handler(Looper.getMainLooper())

    // APP STARTUP AND SESSION
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        db = HistoryDb(this)
        accounts = AccountStore(db)
        val saved = getPreferences(MODE_PRIVATE).getLong("user_id", -1)
        if (saved > 0) user = accounts.get(saved)
        showSplash()
    }

    override fun setContentView(layoutResID: Int) {
        super.setContentView(layoutResID)
        AppFonts.applyTo(findViewById<View>(android.R.id.content))
    }

    private fun showSplash() {
        screen = "splash"
        setContentView(R.layout.screen_splash)
        click(R.id.get_started) {
            if (user == null) showLogin() else showHome()
        }
        if (user != null) splashHandler.postDelayed({
            if (!isDestroyed && screen == "splash") showHome()
        }, 900)
    }

    private fun session(account: UserAccount) {
        user = account
        trendQuestionCount = null
        trendCategory = null
        getPreferences(MODE_PRIVATE).edit().putLong("user_id", account.id).apply()
        latest = null
        showHome()
    }

    private fun input(id: Int): String = findViewById<EditText>(id).text.toString()
    private fun validEmail(email: String) = Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    private fun authError(message: String) { put(R.id.auth_error, message) }

    // ACCOUNT REGISTRATION AND LOGIN
    private fun togglePassword(id: Int, toggle: Int) {
        val field = findViewById<EditText>(id)
        click(toggle) {
            val hidden = field.transformationMethod is PasswordTransformationMethod
            field.transformationMethod = if (hidden) null else PasswordTransformationMethod.getInstance()
            field.setSelection(field.text.length)
            put(toggle, if (hidden) "Hide" else "Show")
        }
    }

    // Hashing and database credential verification run outside the UI thread.
    private fun <T> authenticate(button: Int, work: () -> T, done: (T) -> Unit) {
        if (authBusy) return
        authBusy = true
        val name = screen
        val original = view(button).text
        view(button).isEnabled = false
        put(button, "Please wait…")
        authError("")
        executor.execute {
            val result = runCatching(work)
            runOnUiThread {
                if (isDestroyed || screen != name) {
                    authBusy = false;
                    return@runOnUiThread
                }
                authBusy = false
                view(button).isEnabled = true
                view(button).text = original
                result.fold(onSuccess = { done(it) }, onFailure = { authError(it.message ?: "Something went wrong. Try again.") })
            }
        }
    }

    private fun showLogin(prefill: String = "") {
        show(R.layout.screen_login, "login", "Log In", true)
        findViewById<EditText>(R.id.email).setText(prefill)
        togglePassword(R.id.password, R.id.password_toggle)
        click(R.id.signup_link) { if (!authBusy) showRegister() }
        click(R.id.forgot) { if (!authBusy) showReset(input(R.id.email)) }
        click(R.id.login) {
            val email = input(R.id.email)
            val password = input(R.id.password)
            if (!validEmail(email) || password.isEmpty()) {
                authError("Enter a valid email and password.");
                return@click
            }
            authenticate(R.id.login, { accounts.login(email, password) }) { account ->
                if (account == null) authError("Incorrect email or password on this device.") else session(account)
            }
        }
    }

    private fun showRegister() {
        show(R.layout.screen_register, "register", "Create Account", true)
        togglePassword(R.id.password, R.id.password_toggle)
        togglePassword(R.id.confirm_password, R.id.confirm_password_toggle)
        click(R.id.login_link) { if (!authBusy) showLogin() }
        click(R.id.signup) {
            val name = input(R.id.full_name).trim()
            val email = input(R.id.email)
            val password = input(R.id.password)
            val confirm = input(R.id.confirm_password)
            if (name.length < 2) {
                authError("Enter your full name.");
                return@click
            }
            if (!validEmail(email)) {
                authError("Enter a valid email address.");
                return@click
            }
            if (password.length < 8) {
                authError("Use at least 8 characters for your password.");
                return@click
            }
            if (password != confirm) {
                authError("Passwords do not match.");
                return@click
            }
            authenticate(R.id.signup, { accounts.register(name, email, password) }) { registered ->
                AlertDialog.Builder(this).setTitle("Save your recovery code")
                    .setMessage("This account is stored on this phone. Save this code somewhere private; it is needed if you forget your password. No recovery email is sent.\n\n${registered.recoveryCode}")
                    .setCancelable(false)
                    .setPositiveButton("Saved, continue") { _, _ -> session(registered.account) }.show()
            }
        }
    }

    private fun showReset(prefill: String) {
        show(R.layout.screen_reset, "reset", "Reset Password", true)
        findViewById<EditText>(R.id.email).setText(prefill)
        togglePassword(R.id.password, R.id.password_toggle)
        click(R.id.login_link) { if (!authBusy) showLogin(input(R.id.email)) }
        click(R.id.reset) {
            val email = input(R.id.email)
            val recovery = input(R.id.recovery_code)
            val password = input(R.id.password)
            if (!validEmail(email) || recovery.isBlank() || password.length < 8) {
                authError("Enter your email, recovery code, and a new password of at least 8 characters."); return@click
            }
            authenticate(R.id.reset, { accounts.resetPassword(email, recovery, password) }) { reset ->
                if (reset) {
                    Toast.makeText(this, "Password updated.", Toast.LENGTH_SHORT).show()
                    showLogin(email)
                } else authError("Email or recovery code is incorrect.")
            }
        }
    }

    // SCREEN AND VIEW HELPERS
    private fun view(id: Int): TextView = findViewById(id)
    private fun put(id: Int, value: String) { view(id).text = value }
    private fun click(id: Int, action: () -> Unit) { findViewById<View>(id).setOnClickListener { action() } }
    private fun container(id: Int): LinearLayout = findViewById(id)
    private fun px(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun color(value: String) = Color.parseColor(value)
    private fun cap(s: String) = s.replaceFirstChar { it.uppercase() }
    private fun duration(s: Int) = String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
    private fun date(t: Long) = SimpleDateFormat("MMM d, yyyy • h:mm a", Locale.getDefault()).format(Date(t))

    private fun show(layout: Int, name: String, title: String, back: Boolean = true) {
        screen = name
        setContentView(layout)
        findViewById<TextView>(R.id.title)?.apply { text = title }
        findViewById<View>(R.id.back)?.apply {
            visibility = if (back) View.VISIBLE else View.GONE
            setOnClickListener { onBackPressed() }
        }
        setupNav(name)
    }

    private fun setupNav(name: String) {
        val nav = listOf(R.id.nav_home to "home", R.id.nav_quiz to "category", R.id.nav_history to "history", R.id.nav_profile to "profile")
        nav.forEach { (id, destination) ->
            findViewById<View>(id)?.apply {
                if (name == destination || (name == "performance" && destination == "profile")) {
                    setBackgroundResource(R.drawable.nav_active)
                    isSelected = true
                }
                setOnClickListener {
                    when (destination) {
                        "home" -> showHome()
                        "category" -> showCategories()
                        "history" -> {
                            historyFilter = "All";
                            showHistory()
                        }
                        "profile" -> showProfile()
                    }
                }
            }
        }
    }

    // PROFILE AND PASSWORD SETTINGS
    private fun showProfile() {
        val account = user ?: run {
            showLogin();
            return
        }
        show(R.layout.screen_profile, "profile", "Profile")
        val list = db.all(account.id)
        put(R.id.profile_name, account.name)
        val initials = account.name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            .take(2).joinToString("") { it.take(1).uppercase(Locale.ROOT) }
        put(R.id.profile_avatar, initials.ifBlank { "L" })
        put(R.id.profile_quizzes, list.size.toString())
        put(R.id.profile_average, averageScore(list))
        put(R.id.profile_streak, bestStreak(list).toString())
        put(R.id.profile_account_email, account.email)
        click(R.id.profile_progress) { showPerformance() }
        click(R.id.edit_name) {
            val entry = EditText(this).apply {
                setText(account.name);
                setSelectAllOnFocus(true);
                setSingleLine(true);
                typeface = AppFonts.regular(context)
            }
            val dialog = AlertDialog.Builder(this).setTitle("Edit display name").setView(entry)
                .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create()
            dialog.setOnShowListener {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val name = entry.text.toString().trim()
                    if (name.length < 2) entry.error = "Enter at least two characters"
                    else {
                        accounts.changeName(account.id, name)
                        user = accounts.get(account.id)
                        dialog.dismiss()
                        showProfile()
                    }
                }
            }
            dialog.show()
        }
        click(R.id.change_password) { showChangePassword() }
        click(R.id.logout) {
            AlertDialog.Builder(this).setTitle("Log out?")
                .setMessage("Your quiz progress and history stay on this phone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Log Out") { _, _ ->
                    stopClock()
                    user = null
                    latest = null
                    getPreferences(MODE_PRIVATE).edit().remove("user_id").apply()
                    showLogin()
                }.show()
        }
    }

    private fun showChangePassword() {
        val account = user ?: run {
            showLogin();
            return
        }
        show(R.layout.screen_change_password, "change_password", "Change Password")
        togglePassword(R.id.current_password, R.id.current_password_toggle)
        togglePassword(R.id.password, R.id.password_toggle)
        togglePassword(R.id.confirm_password, R.id.confirm_password_toggle)
        click(R.id.save_password) {
            val current = input(R.id.current_password)
            val newPassword = input(R.id.password)
            val confirmation = input(R.id.confirm_password)
            if (current.isEmpty()) {
                authError("Enter your current password."); return@click
            }
            if (newPassword.length < 8) {
                authError("Use at least 8 characters for your new password."); return@click
            }
            if (newPassword == current) {
                authError("Choose a password different from your current password."); return@click
            }
            if (newPassword != confirmation) {
                authError("New passwords do not match."); return@click
            }
            hideKeyboard()
            authenticate(R.id.save_password, { accounts.changePassword(account.id, current, newPassword) }) { changed ->
                if (changed) {
                    Toast.makeText(this, "Password changed successfully.", Toast.LENGTH_SHORT).show()
                    showProfile()
                } else {
                    authError("Current password is incorrect. Please try again.")
                }
            }
        }
    }

    // REUSABLE UI COMPONENTS
    private fun label(text: String, size: Float = 16f, bold: Boolean = false,
                      tint: String = "#163F2B"): TextView = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color(tint))
        typeface = if (bold) AppFonts.bold(context) else AppFonts.regular(context)
    }

    private fun icon(resource: Int, size: Int): ImageView = ImageView(this).apply {
        setImageResource(resource)
        layoutParams = LinearLayout.LayoutParams(px(size), px(size))
        scaleType = ImageView.ScaleType.FIT_CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun categoryIcon(id: Int): Int = when (id) {
        9 -> R.drawable.ic_bulb
        17 -> R.drawable.ic_science
        23 -> R.drawable.ic_history
        22 -> R.drawable.ic_globe
        11 -> R.drawable.ic_movie
        21 -> R.drawable.ic_sports
        18 -> R.drawable.ic_laptop
        else -> R.drawable.ic_books
    }

    private fun tile(item: Category, chosen: Boolean, action: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            minimumHeight = px(105)
            setPadding(px(8), px(12), px(8), px(12))
            setBackgroundResource(if (chosen) R.drawable.selected else R.drawable.card)
            elevation = px(1).toFloat()
            addView(icon(categoryIcon(item.id), 43))
            addView(label(item.name, 15f, true).apply {
                gravity = Gravity.CENTER
                setPadding(0, px(7), 0, 0)
            })
            isSelected = chosen
            contentDescription = item.name + (if (chosen) ", selected" else "")
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

    private fun choice(title: String, desc: String, mark: String, chosen: Boolean, tint: String,
                       action: () -> Unit): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = px(59)
        setPadding(px(13), px(11), px(13), px(11))
        setBackgroundResource(if (chosen) R.drawable.selected else R.drawable.card)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(9) }
        addView(label(mark, 23f, true, tint).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(px(55), -2)
        })
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            addView(label(title, 16f, true))
            if (desc.isNotEmpty()) addView(label(desc, 12f, false, "#4C6252").apply { setPadding(0, px(3), 0, 0) })
        })
        addView(label(if (chosen) "◉" else "○", 21f, true, if (chosen) "#286941" else "#78947D"))
        isSelected = chosen
        isClickable = true
        isFocusable = true
        setOnClickListener { action() }
    }

    private fun row(text: String, background: Int = R.drawable.card, size: Float = 17f,
                    centered: Boolean = false, action: (() -> Unit)? = null): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color("#183B29"))
            typeface = AppFonts.medium(context)
            setPadding(px(16), px(18), px(16), px(18))
            gravity = if (centered) Gravity.CENTER else Gravity.CENTER_VERTICAL
            setBackgroundResource(background)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(9) }
            if (action != null) {
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
            }
        }
    }

    private fun averageScore(attempts: List<Attempt>): String {
        val valid = attempts.filter { it.total > 0 }
        if (valid.isEmpty()) return "—"
        val averagePercent = valid.map { 100.0 * it.score / it.total }.average()
        return String.format(Locale.US, "%.0f%%", averagePercent)
    }

    private fun bestStreak(attempts: List<Attempt>): Int {
        var best = 0
        attempts.forEach { attempt ->
            var streak = 0
            val answers = JSONArray(attempt.answers)
            for (i in 0 until answers.length()) {
                streak = if (answers.getJSONObject(i).optBoolean("isCorrect")) streak+1 else 0
                best = maxOf(best, streak)
            }
        }
        return best
    }

    // HOME DASHBOARD
    private fun showHome() {
        val account = user ?: run {
            showLogin();
            return
        }
        stopClock()
        show(R.layout.screen_home, "home", "AralQuest", false)
        val attempts = db.all(account.id)
        put(R.id.greeting, "Hello, ${account.name.substringBefore(" ")}! 👋")
        val calendar = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val todayStart = calendar.timeInMillis
        calendar.add(java.util.Calendar.DAY_OF_YEAR, 1)
        val tomorrowStart = calendar.timeInMillis
        val todaysAttempts = attempts.filter { it.date in todayStart until tomorrowStart }

        put(R.id.recent_title, "Today's Activity")
        val recent = container(R.id.recent_activity)
        if (todaysAttempts.isEmpty()) {
            recent.addView(row("No quizzes completed today. Start a quiz!", size = 14f))
        } else {
            todaysAttempts.forEach { attempt ->
                recent.addView(attemptCard(attempt) { showDetails(attempt, "home") })
            }
        }
        click(R.id.start) { showCategories() }
        click(R.id.history) {
            historyFilter = "All";
            showHistory()
        }
        click(R.id.performance) { showPerformance() }
        click(R.id.profile) { showProfile() }
        click(R.id.home_profile_icon) { showProfile() }
        click(R.id.credits) {
            AlertDialog.Builder(this).setTitle("Question source")
                .setMessage("Open Trivia Database (opentdb.com). Trivia questions are provided under CC BY-SA 4.0. AralQuest is an independent educational application.")
                .setPositiveButton("OK", null).show()
        }
    }

    // QUIZ CATEGORY AND CONFIGURATION
    private fun showCategories() {
        show(R.layout.screen_category, "category", "Select Category")
        val grid = container(R.id.category_grid)
        for (items in TriviaApi.categories.chunked(2)) {
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (item in items) {
                val tile = tile(item, category == item) {
                    category = item
                    showCategories()
                }
                tile.layoutParams = LinearLayout.LayoutParams(0, px(112), 1f).apply {
                    setMargins(px(4), 0, px(4), px(10))
                }
                line.addView(tile)
            }
            grid.addView(line)
        }
        click(R.id.next) { showSetup() }
    }

    private fun typeLabel(key: String) = when (key) {
        "boolean" -> "True or False"
        "identification" -> "Identification"
        else -> "Multiple Choice"
    }

    private fun showSetup() {
        show(R.layout.screen_setup, "setup", "Quiz Settings")
        put(R.id.selected_category, category.name)
        findViewById<ImageView>(R.id.setup_art).setImageResource(categoryIcon(category.id))
        put(R.id.setup_hint, "Test your knowledge in ${category.name.lowercase()}.")
        renderSetupOptions()
        click(R.id.start_quiz) { loadQuiz() }
    }

    private fun setupChip(text: String, chosen: Boolean, action: () -> Unit): TextView =
        label(text, 15f, true).apply {
            gravity = Gravity.CENTER
            setPadding(px(8), px(13), px(8), px(13))
            setBackgroundResource(if (chosen) R.drawable.selected else R.drawable.card)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(px(4), px(4), px(4), px(4)) }
            isSelected = chosen
            contentDescription = text + (if (chosen) ", selected" else "")
            isClickable = true
            isFocusable = true
            setOnClickListener { if (!fetching) action() }
        }

    private fun renderSetupOptions() {
        val difficulties = container(R.id.difficulty_list)
        difficulties.removeAllViews()
        val descriptions = listOf(Triple("Easy", "Great for beginners", "▂"),
            Triple("Medium", "A bit more challenging", "▂▅"), Triple("Hard", "For quiz masters", "▂▅▇"))
        for ((name, desc, mark) in descriptions) {
            val tint = when (name) {
                "Easy" -> "#1BA35B";
                "Medium" -> "#A67B10";
                else -> "#C94646"
            }
            difficulties.addView(choice(name, desc, mark, difficulty == name.lowercase(), tint) {
                if (!fetching) {
                    difficulty = name.lowercase();
                    renderSetupOptions()
                }
            })
        }
        val types = container(R.id.type_list)
        types.removeAllViews()
        for ((key, name, mark) in listOf(Triple("multiple", "Multiple Choice", "▤"),
            Triple("boolean", "True or False", "✓"), Triple("identification", "Identification", "Aa"))) {
            val desc = when (key) {
                "multiple" -> "Select the correct answer";
                "boolean" -> "Choose true or false";
                else -> "Type the answer yourself"
            }
            types.addView(choice(name, desc, mark, type == key, "#286941") {
                if (!fetching) {
                    type = key;
                    renderSetupOptions()
                }
            })
        }
        val amounts = container(R.id.amount_list)
        amounts.removeAllViews()
        TriviaApi.questionCounts.chunked(3).forEach { group ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            group.forEach { count ->
                line.addView(setupChip("$count", questionCount == count) {
                    questionCount = count; renderSetupOptions()
                })
            }
            amounts.addView(line)
        }
        val clocks = container(R.id.timer_options)
        clocks.removeAllViews()
        clocks.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(setupChip("With timer", timerEnabled) {
                timerEnabled = true;
                renderSetupOptions()
            })
            addView(setupChip("No timer", !timerEnabled) {
                timerEnabled = false;
                renderSetupOptions()
            })
        })
        put(R.id.settings_summary, "${questionCount} questions • ${if(timerEnabled) "30 sec per question" else "No time limit"}\n${cap(difficulty)} • ${typeLabel(type)}")
    }

    // LOAD QUIZ QUESTIONS
    private fun loadQuiz() {
        if (fetching) return
        fetching = true
        val token = ++requestId
        val c = category
        val d = difficulty
        val t = type
        val count = questionCount
        val timed = timerEnabled
        put(R.id.loading, "Loading questions from Open Trivia DB…")
        put(R.id.start_quiz, "Loading questions…")
        view(R.id.start_quiz).isEnabled = false
        view(R.id.start_quiz).alpha = .55f
        executor.execute {
            val result = runCatching { TriviaApi.fetch(c, d, t, count) }
            runOnUiThread {
                if (isDestroyed || token != requestId || screen != "setup") return@runOnUiThread
                fetching = false
                result.fold(onSuccess = {
                    questions = it
                    index = 0
                    answers = MutableList(it.size) { null }
                    remainingMs = LongArray(it.size) { 30_000L }
                    spentMs = LongArray(it.size)
                    quizTimed = timed
                    quizFinished = false
                    showQuestion()
                }, onFailure = {
                    view(R.id.start_quiz).isEnabled = true
                    view(R.id.start_quiz).alpha = 1f
                    put(R.id.loading, "")
                    put(R.id.start_quiz, "Start Quiz")
                    AlertDialog.Builder(this).setTitle("Unable to load quiz")
                        .setMessage(it.message ?: "Check your internet connection and try again.")
                        .setPositiveButton("OK", null).show()
                })
            }
        }
    }

    // QUIZ NAVIGATION AND TIMER
    private fun hideKeyboard() {
        currentFocus?.let { focused ->
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
                .hideSoftInputFromWindow(focused.windowToken, 0)
            focused.clearFocus()
        }
    }

    private fun stopClock() {
        timer?.cancel()
        timer = null
        if (clockRunning && index in spentMs.indices) {
            val elapsed = (SystemClock.elapsedRealtime()-questionStarted).coerceAtLeast(0L)
            val consumed = if (quizTimed) elapsed.coerceAtMost(remainingMs[index]) else elapsed
            spentMs[index] += consumed
            if (quizTimed) remainingMs[index] = (remainingMs[index]-consumed).coerceAtLeast(0L)
        }
        clockRunning = false
    }

    private fun canAnswer(): Boolean = !quizTimed || remainingMs[index] > 0L

    private fun showQuestion() {
        stopClock()
        show(R.layout.screen_quiz, "quiz", "Quiz")
        val q = questions[index]
        put(R.id.progress_label, "Question ${index+1} of ${questions.size}")
        findViewById<ProgressBar>(R.id.progress).apply {
            max = questions.size;
            progress = index+1
        }
        put(R.id.quiz_type, typeLabel(q.type))
        put(R.id.question, q.text)
        put(R.id.submit, if (index == questions.lastIndex) "Review & Submit" else "Next  →")
        view(R.id.previous).isEnabled = index > 0
        view(R.id.previous).alpha = if (index > 0) 1f else .42f
        click(R.id.previous) {
            if (index > 0) {
                hideKeyboard()
                stopClock()
                index--
                showQuestion()
            }
        }
        click(R.id.submit) {
            hideKeyboard()
            stopClock()
            if (index<questions.lastIndex) {
                index++;
                showQuestion()
            }
            else showQuizReview()
        }
        click(R.id.review_questions) { showQuizReview() }
        put(R.id.clear_choice, if (q.type == "identification") "Clear My Answer" else "Clear My Choice")
        click(R.id.clear_choice) {
            if (clockRunning && canAnswer() && !answers[index].isNullOrBlank()) {
                hideKeyboard()
                answers[index] = null
                renderAnswers()
                updateReviewButton()
            }
        }
        updateReviewButton()
        renderAnswers()

        if (!quizTimed) {
            put(R.id.timer, "No timer")
            questionStarted = SystemClock.elapsedRealtime()
            clockRunning = true
            return
        }
        val ms = remainingMs[index]
        put(R.id.timer, if (ms <= 0L) "Time expired" else "◷  ${duration(((ms+999)/1000).toInt())}")
        if (ms <= 0L) return
        questionStarted = SystemClock.elapsedRealtime()
        clockRunning = true
        val timedIndex = index
        timer = object:CountDownTimer(ms, 250) {
            override fun onTick(ms:Long) {
                if (screen == "quiz" && index == timedIndex) put(R.id.timer, "◷  ${duration(((ms+999)/1000).toInt())}")
            }
            override fun onFinish() {
                if (screen != "quiz" || quizFinished || !clockRunning || index != timedIndex) return
                stopClock()
                spentMs[index] += remainingMs[index]
                remainingMs[index] = 0
                hideKeyboard()
                if (index<questions.lastIndex) {
                    index++;
                    showQuestion()
                }
                else showQuizReview()
            }
        }.start()
    }

    // ANSWER INPUT AND SELECTION
    private fun renderAnswers() {
        val q = questions[index]
        val holder = container(R.id.answers)
        holder.removeAllViews()
        if (q.type == "identification") {
            val questionIndex = index
            holder.addView(label("Your answer", 16f, true).apply { setPadding(0, 0, 0, px(8)) })
            val entry = EditText(this).apply {
                layoutParams = LinearLayout.LayoutParams(-1, -2)
                setBackgroundResource(R.drawable.field)
                setPadding(px(15), px(15), px(15), px(15))
                minimumHeight = px(62)
                textSize = 17f
                setTextColor(color("#163F2B"))
                setHintTextColor(color("#4C6252"))
                hint = "Type your answer here"
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                setSingleLine(false)
                typeface = AppFonts.regular(context)
                maxLines = 3
                filters = arrayOf(InputFilter.LengthFilter(200))
                setText(answers[questionIndex].orEmpty())
                isEnabled = canAnswer()
                addTextChangedListener(object:TextWatcher {
                    override fun beforeTextChanged(s:CharSequence?, start:Int, count:Int, after:Int) = Unit
                    override fun onTextChanged(s:CharSequence?, start:Int, before:Int, count:Int) = Unit
                    override fun afterTextChanged(s:Editable?) {
                        if (screen == "quiz" && questionIndex == index && clockRunning && canAnswer()) {
                            answers[questionIndex] = s?.toString()?.takeIf { it.isNotBlank() }
                            updateReviewButton()
                        }
                    }
                })
            }
            holder.addView(entry)
            holder.addView(label(if (canAnswer()) "Capitalization and extra spaces do not affect your answer." else "Time expired. Your answer is locked.",
                13f, false, "#4C6252").apply { setPadding(0, px(9), 0, 0) })
            holder.isFocusableInTouchMode = true
            holder.requestFocus()
            return
        }
        q.options.forEach { option ->
            val active = answers[index] == option
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = px(58)
                setPadding(px(13), px(12), px(13), px(12))
                setBackgroundResource(if (active) R.drawable.selected else R.drawable.card)
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(10) }
                addView(label(if (active) "◉" else "○", 24f, true, if (active) "#286941" else "#78947D").apply {
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(px(34), px(36))
                })
                addView(label(option, 16f, true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f);
                    setPadding(px(9), 0, 0, 0)
                })
                isSelected = active
                isClickable = canAnswer()
                isFocusable = true
                setOnClickListener {
                    if (canAnswer() && clockRunning) {
                        answers[index] = option
                        updateReviewButton()
                        renderAnswers()
                    }
                }
                if (!canAnswer()) alpha = .65f
            }
            holder.addView(chip)
        }
    }

    private fun answeredCount(): Int = answers.count { !it.isNullOrBlank() }

    private fun updateReviewButton() {
        put(R.id.review_questions, "Review Questions  •  ${answeredCount()}/${questions.size} answered")
        val canClear = canAnswer() && !answers[index].isNullOrBlank()
        view(R.id.clear_choice).isEnabled = canClear
        view(R.id.clear_choice).alpha = if (canClear) 1f else .42f
    }

    /** Review only shows completion status, never correctness or the correct answers. */
    private fun showQuizReview() {
        if (quizFinished || questions.isEmpty()) return
        hideKeyboard()
        stopClock()
        show(R.layout.screen_quiz_review, "review", "Review Quiz")

        val answered = answeredCount()
        val missing = questions.size - answered
        put(R.id.review_answered, "$answered")
        put(R.id.review_missing, "$missing")
        put(R.id.review_total, "${questions.size} questions")
        put(R.id.review_instructions, if (quizTimed)
            "Tap a question to revisit it. Questions with no time remaining are locked. Answers are checked only after submitting."
            else "Tap any question to revisit or change your answer. Answers are checked only after submitting.")

        val table = container(R.id.review_rows)
        val selectable = android.util.TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackground, selectable, true)
        for (i in questions.indices) {
            val isAnswered = !answers[i].isNullOrBlank()
            val expired = quizTimed && remainingMs[i] <= 0L
            val status = if (isAnswered) "Answered" else "Not answered"
            val tint = if (isAnswered) "#215D38" else "#775215"

            if (i > 0) table.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(-1, px(1))
                setBackgroundColor(color("#DCECDD"))
            })
            // A table row, not an individual card. Click either column to revisit.
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = px(52)
                layoutParams = LinearLayout.LayoutParams(-1, -2)
                setPadding(px(12), px(10), px(12), px(10))
                if (selectable.resourceId != 0) setBackgroundResource(selectable.resourceId)

                addView(label("Q${i + 1}", 15f, true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, -2, 0.4f)
                })
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.END
                    layoutParams = LinearLayout.LayoutParams(0, -2, 0.6f)
                    addView(label(status, 14f, true, tint).apply {
                        gravity = Gravity.END
                    })
                    if (expired) addView(label("Time expired", 11f, false, "#5C665F").apply {
                        gravity = Gravity.END
                        setPadding(0, px(3), 0, 0)
                    })
                })
                contentDescription = "Question ${i + 1}, $status" + if (expired) ", time expired" else ""
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    index = i
                    showQuestion()
                }
            }
            table.addView(line)
        }
        click(R.id.review_continue) { showQuestion() }
        click(R.id.review_submit) {
            if (answeredCount() == questions.size) finishQuiz()
            else {
                val unanswered = questions.size - answeredCount()
                AlertDialog.Builder(this).setTitle("Submit quiz?")
                    .setMessage("You still have $unanswered unanswered question(s). These will receive no points. Submit your quiz now?")
                    .setNegativeButton("Keep reviewing", null)
                    .setPositiveButton("Submit") { _, _ -> finishQuiz() }.show()
            }
        }
    }

    // SCORING AND QUIZ RESULTS
    private fun finishQuiz() {
        if (quizFinished || screen != "review") return
        val account = user ?: return
        hideKeyboard()
        stopClock()
        quizFinished = true
        var score = 0
        val reviews = JSONArray()
        questions.forEachIndexed { i, q ->
            val answer = answers[i]
            val correct = TriviaApi.isCorrect(q, answer)
            if (correct) score++
            reviews.put(JSONObject().apply {
                put("question", q.text)
                put("correct", q.correct)
                put("selected", answer?.trim()?.takeIf { it.isNotBlank() } ?: "No answer")
                put("answered", !answer.isNullOrBlank())
                put("isCorrect", correct)
            })
        }
        val elapsedSeconds = (spentMs.sum()/1000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val attempt = Attempt(category = category.name, difficulty = difficulty, score = score, total = questions.size,
            seconds = elapsedSeconds, date = System.currentTimeMillis(), answers = reviews.toString())
        latest = attempt.copy(id = db.save(account.id, attempt))
        showResults(latest!!)
    }

    private fun scoreStatus(a: Attempt): String = when {
        a.percent >= 75 -> "Passed"
        a.percent >= 60 -> "Needs Improvement"
        else -> "Needs More Practice"
    }

    private fun scoreBackground(a: Attempt): Int = when {
        a.percent >= 75 -> R.drawable.green
        a.percent >= 60 -> R.drawable.gold_pill
        else -> R.drawable.red
    }

    private fun showResults(a: Attempt) {
        show(R.layout.screen_results, "results", "Quiz Results")
        put(R.id.score, a.rawScore)
        put(R.id.result_title, if (a.percent >= 75) "Great Job!" else "Keep Practicing!")
        put(R.id.result_status, scoreStatus(a))
        view(R.id.result_status).setBackgroundResource(scoreBackground(a))
        val passingScore = ((a.total.toLong() * 75 + 99) / 100).toInt()
        put(R.id.passing_score, "Passing score: $passingScore/${a.total}")
        put(R.id.result_category, "${a.category} • ${cap(a.difficulty)}")
        val reviewData = JSONArray(a.answers)
        val unanswered = (0 until reviewData.length()).count { !wasAnswered(reviewData.getJSONObject(it)) }
        val incorrect = (a.total - a.score - unanswered).coerceAtLeast(0)
        put(R.id.summary_data, "▤  Category:  ${a.category}\n▥  Difficulty:  ${cap(a.difficulty)}\n◷  Time Taken:  ${duration(a.seconds)}\n✓  Correct: ${a.score}   •   Incorrect: $incorrect\nUnanswered: $unanswered")
        click(R.id.details) { showDetails(a, "results") }
        click(R.id.home) { showHome() }
    }

    private fun attemptCard(a: Attempt, flat: Boolean = false, action: () -> Unit): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = if (flat) 0 else px(9) }
        setPadding(px(12), px(14), px(12), px(14))
        if (!flat) setBackgroundResource(R.drawable.card)
        addView(icon(R.drawable.ill_trophy, 34))
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = px(12) }
            addView(label(a.category, 15f, true))
            addView(label("${cap(a.difficulty)} • ${a.total} questions", 12f, false, "#4C6252"))
            addView(label(date(a.date), 11f, false, "#4C6252").apply { setPadding(0, px(4), 0, 0) })
        })
        addView(label(a.rawScore, 15f, true).apply {
            setBackgroundResource(scoreBackground(a))
            contentDescription = "${a.rawScore}, ${scoreStatus(a)}"
            gravity = Gravity.CENTER
            setPadding(px(9), px(7), px(9), px(7))
        })
        addView(label("›", 25f, true).apply { setPadding(px(7), 0, 0, 0) })
        isClickable = true
        isFocusable = true
        setOnClickListener { action() }
    }

    // QUIZ HISTORY
    private fun showHistory() {
        val account = user ?: run {
            showLogin();
            return
        }
        show(R.layout.screen_history, "history", "Quiz History")
        val attempts = db.all(account.id)
        val filterBar = container(R.id.history_filters)
        val categories = listOf("All") + TriviaApi.categories.map { it.name } +
            attempts.map { it.category }.filter { it !in TriviaApi.categories.map { cat -> cat.name } }.distinct()
        if (historyFilter !in categories) historyFilter = "All"
        val chips = mutableMapOf<String, TextView>()
        fun renderList() {
            val list = container(R.id.history_list)
            list.removeAllViews()
            val filtered = attempts.filter { historyFilter == "All" || it.category == historyFilter }
            if (filtered.isEmpty()) list.addView(row(
                if (historyFilter == "All") "No quizzes yet. Complete a quiz to see your history."
                else "No completed quizzes in this category.", centered = true, size = 14f))
            filtered.forEachIndexed { i, a ->
                list.addView(attemptCard(a, flat = true) { showDetails(a, "history") })
                if (i<filtered.lastIndex) list.addView(View(this).apply {
                    setBackgroundColor(color("#D4E6D1"))
                    layoutParams = LinearLayout.LayoutParams(-1, px(1)).apply {
                        marginStart = px(10);
                        marginEnd = px(10)
                    }
                })
            }
            chips.forEach { (key, chip) ->
                chip.setTextColor(color(if (key == historyFilter) "#FFFFFF" else "#163F2B"))
                chip.setBackgroundResource(if (key == historyFilter) R.drawable.primary else R.drawable.card)
            }
        }
        categories.forEach { name ->
            val caption = if (name == "General Knowledge") "General" else name
            val chip = label(caption, 13f, true).apply {
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(8) }
                setPadding(px(15), px(10), px(15), px(10))
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    historyFilter = name;
                    renderList()
                }
            }
            chips[name] = chip
            filterBar.addView(chip)
        }
        renderList()
    }

    // REVIEW COMPLETED QUIZ ANSWERS
    private fun wasAnswered(obj: JSONObject): Boolean =
        obj.optBoolean("answered", obj.optString("selected") != "No answer")

    private fun showDetails(a: Attempt, from: String) {
        detailBack = from
        show(R.layout.screen_details, "details", "View Answers")
        put(R.id.detail_subtitle, "${a.category} • ${cap(a.difficulty)} • ${a.rawScore}")
        val data = JSONArray(a.answers)
        for (i in 0 until data.length()) {
            val obj = data.getJSONObject(i)
            val correct = obj.getBoolean("isCorrect")
            val answered = wasAnswered(obj)
            val resultStatus = if (correct) "Correct" else if (answered) "Incorrect" else "Not answered"
            val reviewCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(15), px(15), px(15), px(15))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(12) }
                setBackgroundResource(R.drawable.card)
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(icon(if (correct) R.drawable.ic_check else R.drawable.ic_wrong, 24))
                    addView(label("Question ${i+1} • $resultStatus", 14f, true,
                        if (correct) "#138344" else "#B63A3A").apply { setPadding(px(9), 0, 0, 0) })
                })
                addView(label(obj.getString("question"), 17f, true).apply { setPadding(0, px(12), 0, px(10)) })
                addView(label("Your answer: ${obj.getString("selected")}", 15f, true,
                    if (correct) "#138344" else "#B63A3A").apply {
                    setPadding(px(12), px(12), px(12), px(12))
                    setBackgroundResource(if (correct) R.drawable.green else R.drawable.red)
                })
                addView(label("Correct answer: ${obj.getString("correct")}", 15f, true, "#138344").apply {
                    setPadding(px(12), px(12), px(12), px(12))
                    setBackgroundResource(R.drawable.green)
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) }
                })
            }
            container(R.id.detail_list).addView(reviewCard)
        }
    }

    // PERFORMANCE MONITORING
    private fun showPerformance() {
        val account = user ?: run {
            showLogin();
            return
        }
        show(R.layout.screen_performance, "performance", "My Performance")
        val list = db.all(account.id)
        // Overall metrics and Recent Scores always use the user's complete quiz history.
        put(R.id.average, averageScore(list))
        put(R.id.quizzes_taken, list.size.toString())
        put(R.id.total_correct, list.sumOf { it.score.toLong() }.toString())

        val counts: List<Int?> = listOf<Int?>(null) + TriviaApi.questionCounts
        val categories: List<String?> = listOf<String?>(null) + TriviaApi.categories.map { it.name }
        fun renderTrend() {
            val questionText = trendQuestionCount?.let { "$it Questions" } ?: "All Questions"
            val categoryText = trendCategory ?: "All Categories"
            put(R.id.trend_question_filter, "$questionText ▾")
            put(R.id.trend_category_filter, "$categoryText ▾")
            view(R.id.trend_question_filter).contentDescription = "Number of questions: $questionText. Change filter."
            view(R.id.trend_category_filter).contentDescription = "Category: $categoryText. Change filter."

            // Filter first, then select the ten latest matching attempts.
            // HistoryDb sorts newest first, so reverse the selected entries for the X-axis.
            val matches = list.filter { a ->
                (trendQuestionCount == null || a.total == trendQuestionCount) &&
                    (trendCategory == null || a.category == trendCategory)
            }.take(10).reversed()

            val chart = findViewById<ScoreTrend>(R.id.score_trend)
            chart.visibility = if (matches.isEmpty()) View.GONE else View.VISIBLE
            view(R.id.trend_empty).visibility = if (matches.isEmpty()) View.VISIBLE else View.GONE
            val selectedCount = trendQuestionCount
            val usePercent = selectedCount == null
            chart.update(
                matches.map { if (usePercent) it.percent else it.score },
                selectedCount ?: 100,
                usePercent
            )
        }

        click(R.id.trend_question_filter) {
            val options = counts.map { it?.let { count -> "$count Questions" } ?: "All Questions" }.toTypedArray()
            AlertDialog.Builder(this).setTitle("Number of Questions")
                .setSingleChoiceItems(options, counts.indexOf(trendQuestionCount)) { dialog, index ->
                    trendQuestionCount = counts[index]
                    dialog.dismiss()
                    renderTrend()
                }.setNegativeButton("Cancel", null).show()
        }
        click(R.id.trend_category_filter) {
            val options = categories.map { it ?: "All Categories" }.toTypedArray()
            AlertDialog.Builder(this).setTitle("Category")
                .setSingleChoiceItems(options, categories.indexOf(trendCategory)) { dialog, index ->
                    trendCategory = categories[index]
                    dialog.dismiss()
                    renderTrend()
                }.setNegativeButton("Cancel", null).show()
        }
        renderTrend()

        if (list.isEmpty()) container(R.id.trend_list).addView(row("Your quiz scores will appear here.", size = 14f))
        list.take(5).forEach { a -> container(R.id.trend_list).addView(attemptCard(a) { showDetails(a, "performance") }) }
    }

    @Deprecated("Uses traditional Android back navigation for this project")
    // BACK NAVIGATION AND CLEANUP
    override fun onBackPressed() {
        if (authBusy) return
        when (screen) {
            "home", "splash" -> super.onBackPressed()
            "login" -> showSplash()
            "register", "reset" -> showLogin()
            "change_password" -> showProfile()
            "category", "history", "performance", "profile", "results" -> showHome()
            "setup" -> {
                requestId++;
                fetching = false;
                showCategories()
            }
            "review" -> showQuestion()
            "details" -> when (detailBack) {
                "results" -> latest?.let { showResults(it) } ?: showHistory()
                "performance" -> showPerformance()
                "home" -> showHome()
                else -> showHistory()
            }
            "quiz" -> {
                hideKeyboard()
                stopClock()
                AlertDialog.Builder(this).setTitle("Leave quiz?")
                    .setMessage("Your current quiz progress will not be saved.")
                    .setNegativeButton("Keep playing") { _, _ -> showQuestion() }
                    .setPositiveButton("Leave") { _, _ -> showHome() }
                    .setOnCancelListener { showQuestion() }.show()
            }
            else -> showHome()
        }
    }

    override fun onDestroy() {
        splashHandler.removeCallbacksAndMessages(null)
        stopClock()
        executor.shutdownNow()
        db.close()
        super.onDestroy()
    }
}
