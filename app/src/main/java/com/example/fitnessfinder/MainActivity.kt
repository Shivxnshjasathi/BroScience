@file:OptIn(ExperimentalAnimationApi::class)

package com.example.fitnessfinder

import android.app.Application
import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// --- 1. DATA CLASSES ---

data class Exercise(
    val name: String?,
    val type: String?,
    val muscle: String?,
    val equipment: String?,
    val difficulty: String?,
    val instructions: String?
)

data class WorkoutItem(
    val exercise: Exercise,
    val isCompleted: Boolean
)

data class UserProfile(
    val name: String,
    val weight: String,
    val height: String,
    val goal: String
)

data class FoodItem(
    val name: String,
    val calories: String,
    val isEaten: Boolean
)


// --- 2. API SERVICE (Retrofit Interface) ---

interface ApiService {
    @GET("v1/exercises")
    suspend fun getExercises(
        @Header("X-Api-Key") apiKey: String,
        @Query("name") name: String? = null,
        @Query("muscle") muscle: String? = null,
        @Query("difficulty") difficulty: String? = null,
        @Query("type") type: String? = null
    ): List<Exercise>
}

// --- 3. APP THEME ---

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF63D2B8),
    onPrimary = Color.Black,
    secondary = Color(0xFF4A4E5A),
    background = Color(0xFF121212),
    surface = Color(0xFF1E1E1E),
    onBackground = Color.White,
    onSurface = Color.White,
    onSurfaceVariant = Color.Gray,
    primaryContainer = Color(0xFF2C2F38)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF38B2AC),
    onPrimary = Color.White,
    secondary = Color(0xFFF0F4F8),
    background = Color(0xFFF8F9FA),
    surface = Color.White,
    onBackground = Color(0xFF1A202C),
    onSurface = Color(0xFF2D3748),
    onSurfaceVariant = Color(0xFF718096),
    primaryContainer = Color(0xFFE6FFFA)
)

@Composable
fun FitnessFinderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography(),
        content = content
    )
}


// --- 4. VIEWMODEL ---

class FitnessViewModel(application: Application) : AndroidViewModel(application) {

    private val TAG = "FitnessViewModel"
    // IMPORTANT: In a production app, this key should be secured, e.g., in build.gradle or a secrets manager.
    private val apiKey = "BnDadCrzry+p4k/8lyU+9Q==HW5HL2nXgTlhFfiW"

    private val retrofit = Retrofit.Builder()
        .baseUrl("https://api.api-ninjas.com/")
        .addConverterFactory(GsonConverterFactory.create())
        .build()
    private val apiService = retrofit.create(ApiService::class.java)

    private val sharedPreferences = application.getSharedPreferences("FitnessFinderPrefs", Context.MODE_PRIVATE)
    private val gson = Gson()

    enum class UiState { INITIAL, LOADING, SUCCESS, ERROR }

    private val _userProfile = MutableLiveData<UserProfile?>()
    val userProfile: LiveData<UserProfile?> = _userProfile
    private val _isOnboardingComplete = MutableLiveData<Boolean>()
    val isOnboardingComplete: LiveData<Boolean> = _isOnboardingComplete

    private val _exerciseState = MutableLiveData(UiState.INITIAL)
    val exerciseState: LiveData<UiState> = _exerciseState
    private val _exercises = MutableLiveData<List<Exercise>>(emptyList())
    val exercises: LiveData<List<Exercise>> = _exercises

    private val _todaysWorkout = MutableLiveData<List<WorkoutItem>>(emptyList())
    val todaysWorkout: LiveData<List<WorkoutItem>> = _todaysWorkout

    private val _todaysFoodLog = MutableLiveData<List<FoodItem>>(emptyList())
    val todaysFoodLog: LiveData<List<FoodItem>> = _todaysFoodLog

    private val _dietPlanState = MutableLiveData(UiState.INITIAL)
    val dietPlanState: LiveData<UiState> = _dietPlanState
    private val _dietPlan = MutableLiveData<String?>(null)
    val dietPlan: LiveData<String?> = _dietPlan

    init {
        loadUserProfile()
        loadWorkoutData()
        loadFoodLogData()
    }

    private fun loadUserProfile() {
        val name = sharedPreferences.getString("user_name", null)
        val weight = sharedPreferences.getString("user_weight", null)
        val height = sharedPreferences.getString("user_height", null)
        val goal = sharedPreferences.getString("user_goal", null)
        if (name != null && weight != null && height != null && goal != null) {
            _userProfile.value = UserProfile(name, weight, height, goal)
            _isOnboardingComplete.value = true
        } else {
            _isOnboardingComplete.value = false
        }
    }

    fun saveUserProfile(name: String, weight: String, height: String, goal: String) {
        sharedPreferences.edit {
            putString("user_name", name)
            putString("user_weight", weight)
            putString("user_height", height)
            putString("user_goal", goal)
            apply()
        }
        _userProfile.value = UserProfile(name, weight, height, goal)
        _isOnboardingComplete.value = true
    }

    fun generateDietPlan() {
        val profile = _userProfile.value ?: return
        if (profile.weight.isBlank() || profile.goal.isBlank()) return
        viewModelScope.launch {
            _dietPlanState.value = UiState.LOADING
            try {
                val prompt = "generate a 30 day diet and gym plan with a routine to lose ${profile.goal} kg for a person who is ${profile.weight} kgs. Format the response using markdown with headers for days and bold for meal types."
                val encodedPrompt = URLEncoder.encode(prompt, "UTF-8")
                val url = URL("https://text.pollinations.ai/$encodedPrompt")
                val result = withContext(Dispatchers.IO) {
                    val connection = url.openConnection() as HttpURLConnection
                    connection.requestMethod = "GET"
                    connection.connectTimeout = 20000
                    connection.readTimeout = 20000
                    connection.inputStream.bufferedReader().use { reader -> reader.readText() }
                }
                _dietPlan.value = result
                _dietPlanState.value = UiState.SUCCESS
            } catch (e: Exception) {
                Log.e(TAG, "Failed to generate diet plan", e)
                _dietPlanState.value = UiState.ERROR
            }
        }
    }

    fun searchExercises(name: String, muscle: String, difficulty: String, type: String) {
        viewModelScope.launch {
            _exerciseState.value = UiState.LOADING
            try {
                val result = apiService.getExercises(apiKey, name.ifBlank { null }, muscle.ifBlank { null }, difficulty.ifBlank { null }, type.ifBlank { null })
                _exercises.value = result
                _exerciseState.value = UiState.SUCCESS
            } catch (e: Exception) {
                when (e) {
                    is HttpException -> Log.e(TAG, "API HTTP Error: ${e.code()} - ${e.response()?.errorBody()?.string()}", e)
                    else -> Log.e(TAG, "API Network Error: ${e.localizedMessage}", e)
                }
                _exerciseState.value = UiState.ERROR
                _exercises.value = emptyList()
            }
        }
    }

    fun addExerciseToWorkout(exercise: Exercise) {
        val currentList = _todaysWorkout.value ?: emptyList()
        if (currentList.none { it.exercise.name == exercise.name }) {
            _todaysWorkout.value = currentList + WorkoutItem(exercise, false)
            saveWorkoutData()
        }
    }

    fun removeExerciseFromWorkout(exerciseName: String) {
        _todaysWorkout.value = _todaysWorkout.value?.filterNot { it.exercise.name == exerciseName }
        saveWorkoutData()
    }

    fun toggleWorkoutCompletion(exerciseName: String) {
        _todaysWorkout.value = _todaysWorkout.value?.map {
            if (it.exercise.name == exerciseName) it.copy(isCompleted = !it.isCompleted) else it
        }
        saveWorkoutData()
    }

    fun addFoodItem(name: String, calories: String) {
        val currentList = _todaysFoodLog.value ?: emptyList()
        if (currentList.none { it.name == name }) {
            _todaysFoodLog.value = currentList + FoodItem(name, calories, false)
            saveFoodLogData()
        }
    }

    fun removeFoodItem(foodName: String) {
        _todaysFoodLog.value = _todaysFoodLog.value?.filterNot { it.name == foodName }
        saveFoodLogData()
    }

    fun toggleFoodCompletion(foodName: String) {
        _todaysFoodLog.value = _todaysFoodLog.value?.map {
            if (it.name == foodName) it.copy(isEaten = !it.isEaten) else it
        }
        saveFoodLogData()
    }

    private fun getTodayDateString(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun loadWorkoutData() {
        val today = getTodayDateString()
        if (sharedPreferences.getString("last_saved_date", null) != today) {
            _todaysWorkout.value = emptyList()
            saveWorkoutData()
        } else {
            val json = sharedPreferences.getString("todays_workout_list", null)
            _todaysWorkout.value = gson.fromJson(json, object : TypeToken<List<WorkoutItem>>() {}.type) ?: emptyList()
        }
    }

    private fun saveWorkoutData() {
        sharedPreferences.edit {
            putString("todays_workout_list", gson.toJson(_todaysWorkout.value))
            putString("last_saved_date", getTodayDateString())
            commit()
        }
    }

    private fun loadFoodLogData() {
        val today = getTodayDateString()
        if (sharedPreferences.getString("last_saved_date", null) != today) {
            _todaysFoodLog.value = emptyList()
            saveFoodLogData()
        } else {
            val json = sharedPreferences.getString("todays_food_log", null)
            _todaysFoodLog.value = gson.fromJson(json, object : TypeToken<List<FoodItem>>() {}.type) ?: emptyList()
        }
    }

    private fun saveFoodLogData() {
        sharedPreferences.edit {
            putString("todays_food_log", gson.toJson(_todaysFoodLog.value))
            putString("last_saved_date", getTodayDateString())
            commit()
        }
    }
}


// --- 5. MAIN ACTIVITY & UI ROUTING ---

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            FitnessFinderTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val viewModel: FitnessViewModel = viewModel(factory = object : ViewModelProvider.Factory {
                        @Suppress("UNCHECKED_CAST")
                        override fun <T : ViewModel> create(modelClass: Class<T>): T = FitnessViewModel(application) as T
                    })
                    val isOnboardingComplete by viewModel.isOnboardingComplete.observeAsState()

                    if (isOnboardingComplete != null) {
                        Crossfade(targetState = isOnboardingComplete, label = "screen_fade", animationSpec = tween(600)) { completed ->
                            if (completed == true) FitnessApp(viewModel) else OnboardingScreen(viewModel)
                        }
                    } else {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            CircularProgressIndicator()
                        }
                    }
                }
            }
        }
    }
}

// --- 6. COMPOSABLE SCREENS ---

@OptIn(ExperimentalAnimationApi::class)
@Composable
fun FitnessApp(viewModel: FitnessViewModel) {
    var selectedScreen by remember { mutableStateOf("Home") }

    Scaffold(
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 8.dp
            ) {
                NavigationBarItem(
                    icon = { Icon(Icons.Filled.Home, "Home") },
                    label = { Text("Home") },
                    selected = selectedScreen == "Home",
                    onClick = { selectedScreen = "Home" }
                )
                NavigationBarItem(
                    icon = { Icon(Icons.Filled.FitnessCenter, "Workout") },
                    label = { Text("Workout") },
                    selected = selectedScreen == "Workout",
                    onClick = { selectedScreen = "Workout" }
                )
                NavigationBarItem(
                    icon = { Icon(Icons.Filled.Menu, "Plan") },
                    label = { Text("Plan") },
                    selected = selectedScreen == "Plan",
                    onClick = { selectedScreen = "Plan" }
                )
                NavigationBarItem(
                    icon = { Icon(Icons.Filled.Person, "Profile") },
                    label = { Text("Profile") },
                    selected = selectedScreen == "Profile",
                    onClick = { selectedScreen = "Profile" }
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        AnimatedContent(
            targetState = selectedScreen,
            modifier = Modifier.padding(paddingValues),
            transitionSpec = {
                slideInHorizontally(initialOffsetX = { fullWidth: Int -> fullWidth }) + fadeIn() with
                        slideOutHorizontally(targetOffsetX = { fullWidth: Int -> -fullWidth }) + fadeOut()
            }, label = "screen_transition"
        ) { targetScreen ->
            when (targetScreen) {
                "Home" -> ExerciseScreen(viewModel)
                "Workout" -> TodaysProgressScreen(viewModel)
                "Plan" -> DietPlanScreen(viewModel)
                "Profile" -> ProfileScreen(viewModel)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProfileScreen(viewModel: FitnessViewModel) {
    val userProfile by viewModel.userProfile.observeAsState()
    val todaysWorkout by viewModel.todaysWorkout.observeAsState(emptyList())
    val todaysFoodLog by viewModel.todaysFoodLog.observeAsState(emptyList())

    // Animation states
    var isVisible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        isVisible = true
    }

    // Statistics calculations
    val exercisesCompleted = todaysWorkout.count { it.isCompleted }
    val caloriesConsumed = todaysFoodLog.filter { it.isEaten }.sumOf { it.calories.toIntOrNull() ?: 0 }
    val workoutsToday = if (todaysWorkout.isNotEmpty()) 1 else 0

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(32.dp))
            AnimatedVisibility(
                visible = isVisible,
                enter = scaleIn(animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessLow)) + fadeIn()
            ) {
                Box {
                    Image(
                        painter = painterResource(id = R.drawable.ic_launcher_background), // Replace with a real user image
                        contentDescription = "Profile Picture",
                        modifier = Modifier
                            .size(120.dp)
                            .clip(CircleShape)
                            .shadow(8.dp, CircleShape),
                        contentScale = ContentScale.Crop
                    )
                    Icon(
                        Icons.Default.Edit,
                        contentDescription = "Edit Profile Image",
                        tint = Color.White,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                            .padding(8.dp)
                            .size(20.dp)
                    )
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(16.dp))
            AnimatedVisibility(
                visible = isVisible,
                enter = slideInVertically(initialOffsetY = { fullHeight: Int -> fullHeight / 2 }) + fadeIn(animationSpec = tween(delayMillis = 200))
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = userProfile?.name ?: "User Name",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Goal: Lose ${userProfile?.goal ?: "0"} kg",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(32.dp))
            AnimatedVisibility(
                visible = isVisible,
                enter = slideInVertically(initialOffsetY = { fullHeight: Int -> fullHeight / 2 }) + fadeIn(animationSpec = tween(delayMillis = 300))
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ProfileStat(label = "Height", value = "${userProfile?.height ?: "0"} cm", icon = Icons.Default.Height)
                        Spacer(modifier = Modifier.width(32.dp)) // Changed from weight to width
                        ProfileStat(label = "Weight", value = "${userProfile?.weight ?: "0"} kg", icon = Icons.Default.MonitorWeight)
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(16.dp))
            AnimatedVisibility(
                visible = isVisible,
                enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(animationSpec = tween(delayMillis = 400))
            ) {
                StatisticsCard(
                    exercisesCompleted = exercisesCompleted,
                    caloriesConsumed = caloriesConsumed,
                    workoutsToday = workoutsToday
                )
            }
        }

        item {
            Spacer(modifier = Modifier.height(12.dp))
        }

        // Menu items
        val menuItems = listOf("Settings", "Logout")
        itemsIndexed(items = menuItems, key = { _, item -> item }) { index, menuItem ->
            AnimatedVisibility(
                visible = isVisible,
                enter = slideInVertically(initialOffsetY = { fullHeight: Int -> fullHeight }) + fadeIn(animationSpec = tween(delayMillis = 500 + index * 100)),
                //modifier = Modifier.animateItemPlacement()
            ) {
                ProfileMenuItem(title = menuItem)
            }
        }
    }
}

@Composable
fun StatisticsCard(exercisesCompleted: Int, caloriesConsumed: Int, workoutsToday: Int) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Today's Summary",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            Divider()
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatItem(icon = Icons.Default.FitnessCenter, label = "Workouts", value = workoutsToday.toString())
                StatItem(icon = Icons.Default.CheckCircle, label = "Exercises", value = exercisesCompleted.toString())
                StatItem(icon = Icons.Default.LocalFireDepartment, label = "Calories", value = "$caloriesConsumed")
            }
        }
    }
}

@Composable
fun StatItem(icon: ImageVector, label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(8.dp))
        Text(text = value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}


@Composable
fun ProfileStat(label: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.height(4.dp))
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}


@Composable
fun ProfileMenuItem(title: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Icon(Icons.Default.ArrowForwardIos, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}


@Composable
fun OnboardingScreen(viewModel: FitnessViewModel) {
    var name by remember { mutableStateOf("") }
    var weight by remember { mutableStateOf("") }
    var height by remember { mutableStateOf("") }
    var goal by remember { mutableStateOf("") }
    var isError by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.FitnessCenter, "App Logo", Modifier.size(80.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("Welcome to BroScience", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Let's get to know you", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(32.dp))

        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Your Name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(value = weight, onValueChange = { weight = it.filter { c -> c.isDigit() } }, label = { Text("Current Weight (kg)") }, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(value = height, onValueChange = { height = it.filter { c -> c.isDigit() } }, label = { Text("Height (cm)") }, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(value = goal, onValueChange = { goal = it.filter { c -> c.isDigit() } }, label = { Text("Weight Loss Goal (kg)") }, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
        Spacer(Modifier.height(8.dp))
        AnimatedVisibility(isError) {
            Text("Please fill out all fields.", color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = {
                if (name.isNotBlank() && weight.isNotBlank() && height.isNotBlank() && goal.isNotBlank()) {
                    viewModel.saveUserProfile(name, weight, height, goal)
                    isError = false
                } else {
                    isError = true
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Icon(Icons.Default.Check, "Save")
            Spacer(Modifier.width(8.dp))
            Text("Get Started")
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ExerciseScreen(viewModel: FitnessViewModel) {
    var name by remember { mutableStateOf("") }
    var selectedMuscle by remember { mutableStateOf("") }
    var selectedDifficulty by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf("") }

    val exerciseState by viewModel.exerciseState.observeAsState(FitnessViewModel.UiState.INITIAL)
    val exercises by viewModel.exercises.observeAsState(emptyList())

    var showBottomSheet by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        if (exerciseState == FitnessViewModel.UiState.INITIAL) {
            viewModel.searchExercises("", "", "", "")
        }
    }

    fun performSearch() {
        keyboardController?.hide()
        viewModel.searchExercises(name, selectedMuscle, selectedDifficulty, selectedType)
    }

    Scaffold(
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showBottomSheet = true },
                containerColor = MaterialTheme.colorScheme.primary,
                icon = { Icon(Icons.Default.Edit, "Filter") },
                text = { Text("Filter") },
                expanded = true
            )
        },
        containerColor = Color.Transparent
    ) { paddingValues ->
        Column(modifier = Modifier
            //.padding(paddingValues)
            .padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Search by exercise name...") }, modifier = Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { performSearch() }), shape = RoundedCornerShape(16.dp), leadingIcon = { Icon(Icons.Default.Search, "Search Icon") })
            Spacer(Modifier.height(16.dp))

            when (exerciseState) {
                FitnessViewModel.UiState.LOADING -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                FitnessViewModel.UiState.SUCCESS -> {
                    if (exercises.isEmpty()) {
                        InfoCard("No exercises found.", "Try adjusting your search or filters.")
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 80.dp)) {
                            items(exercises, key = { it.name ?: it.instructions ?: "" }) { exercise ->
                                ExerciseCard(
                                    exercise,
                                    onAddToWorkout = { viewModel.addExerciseToWorkout(it) },
//                                    modifier = Modifier.animateItemPlacement(
//                                        tween(durationMillis = 300)
//                                    )
                                )
                            }
                        }
                    }
                }
                FitnessViewModel.UiState.ERROR -> InfoCard("An error occurred.", "Please check your connection and try again.")
                else -> InfoCard("Find your perfect workout.", "Use the search bar or filter options to begin.")
            }
        }
    }

    if (showBottomSheet) {
        ModalBottomSheet(onDismissRequest = { showBottomSheet = false }, sheetState = sheetState, containerColor = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .fillMaxWidth()) {
                Text("Filter Options", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                Spacer(Modifier.height(24.dp))
                val muscleGroups = listOf("abdominals", "biceps", "calves", "chest", "forearms", "glutes", "hamstrings", "lats", "lower_back", "quadriceps", "triceps")
                val difficultyLevels = listOf("beginner", "intermediate", "expert")
                val exerciseTypes = listOf("cardio", "strength", "stretching", "powerlifting", "plyometrics")

                Dropdown("Muscle Group", muscleGroups, selectedMuscle) { selectedMuscle = it }
                Spacer(Modifier.height(16.dp))
                Dropdown("Difficulty Level", difficultyLevels, selectedDifficulty) { selectedDifficulty = it }
                Spacer(Modifier.height(16.dp))
                Dropdown("Exercise Type", exerciseTypes, selectedType) { selectedType = it }
                Spacer(Modifier.height(32.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = {
                        selectedMuscle = ""
                        selectedDifficulty = ""
                        selectedType = ""
                    }, modifier = Modifier
                        .weight(1f)
                        .height(52.dp)) { Text("Clear All") }
                    Button(onClick = {
                        performSearch()
                        scope.launch { sheetState.hide() }.invokeOnCompletion { if (!sheetState.isVisible) showBottomSheet = false }
                    }, modifier = Modifier
                        .weight(1f)
                        .height(52.dp)) { Text("Apply") }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
fun TodaysProgressScreen(viewModel: FitnessViewModel) {
    var selectedTabIndex by remember { mutableIntStateOf(0) }
    val tabs = listOf("Workout", "Nutrition")

    Column(modifier = Modifier.fillMaxWidth()) {
        TabRow(selectedTabIndex = selectedTabIndex, containerColor = Color.Transparent) {
            tabs.forEachIndexed { index, title ->
                Tab(selected = selectedTabIndex == index, onClick = { selectedTabIndex = index }, text = { Text(title) })
            }
        }
        AnimatedContent(
            targetState = selectedTabIndex,
            transitionSpec = {
                if (targetState > initialState) {
                    slideInHorizontally { width: Int -> width } + fadeIn() with slideOutHorizontally { width: Int -> -width } + fadeOut()
                } else {
                    slideInHorizontally { width: Int -> -width } + fadeIn() with slideOutHorizontally { width: Int -> width } + fadeOut()
                }.using(SizeTransform(clip = false))
            }, label = "tab_content_animation"
        ) { targetIndex ->
            when (targetIndex) {
                0 -> WorkoutListScreen(viewModel)
                1 -> FoodLogScreen(viewModel)
            }
        }
    }
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WorkoutListScreen(viewModel: FitnessViewModel) {
    val todaysWorkout by viewModel.todaysWorkout.observeAsState(emptyList())

    if (todaysWorkout.isEmpty()) {
        InfoCard("Your workout is empty.", "Add exercises from the 'Home' tab to get started.")
    } else {
        val completedCount = todaysWorkout.count { it.isCompleted }
        val totalCount = todaysWorkout.size
        val progress by animateFloatAsState(
            targetValue = if (totalCount > 0) completedCount.toFloat() / totalCount.toFloat() else 0f,
            animationSpec = spring(),
            label = "progressAnimation"
        )

        Column(modifier = Modifier.padding(16.dp)) {
            Text("Today's Progress", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .weight(1f)
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                )
                Text("$completedCount/$totalCount", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 12.dp))
            }
            Spacer(Modifier.height(16.dp))
            LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(todaysWorkout, key = { it.exercise.name ?: "" }) { item ->
                    WorkoutItemCard(
                        item.exercise,
                        item.isCompleted,
                        onCheckChanged = { viewModel.toggleWorkoutCompletion(item.exercise.name!!) },
                        onRemoveClick = { viewModel.removeExerciseFromWorkout(item.exercise.name!!) },
                       // modifier = Modifier.animateItemPlacement(tween(durationMillis = 250))
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FoodLogScreen(viewModel: FitnessViewModel) {
    val todaysFoodLog by viewModel.todaysFoodLog.observeAsState(emptyList())
    var showDialog by remember { mutableStateOf(false) }

    if (showDialog) {
        AddFoodDialog(onDismiss = { showDialog = false }, onAddFood = { name, calories ->
            viewModel.addFoodItem(name, calories)
            showDialog = false
        })
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { showDialog = true }, containerColor = MaterialTheme.colorScheme.primary) {
                Icon(Icons.Default.Add, "Add Food")
            }
        },
        containerColor = Color.Transparent
    ) { paddingValues ->
        Box(modifier = Modifier.padding(paddingValues)) {
            if (todaysFoodLog.isEmpty()) {
                InfoCard("Your food log is empty.", "Tap the '+' button to add what you've eaten today.")
            } else {
                val totalCalories = todaysFoodLog.sumOf { it.calories.toIntOrNull() ?: 0 }
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Today's Nutrition", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text("Total Calories: $totalCalories kcal", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(16.dp))
                    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(todaysFoodLog, key = { it.name }) { item ->
                            FoodItemCard(
                                item,
                                onCheckChanged = { viewModel.toggleFoodCompletion(item.name) },
                                onRemoveClick = { viewModel.removeFoodItem(item.name) },
                                //modifier = Modifier.animateItemPlacement(tween(durationMillis = 250))
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AddFoodDialog(onDismiss: () -> Unit, onAddFood: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var calories by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Food Item") },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Food Name") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = calories, onValueChange = { calories = it.filter { c -> c.isDigit() } }, label = { Text("Calories (kcal)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
            }
        },
        confirmButton = {
            Button(onClick = { if (name.isNotBlank() && calories.isNotBlank()) onAddFood(name, calories) }) { Text("Add") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun DietPlanScreen(viewModel: FitnessViewModel) {
    val dietPlanState by viewModel.dietPlanState.observeAsState(FitnessViewModel.UiState.INITIAL)
    val dietPlan by viewModel.dietPlan.observeAsState(null)
    val userProfile by viewModel.userProfile.observeAsState()

    Column(modifier = Modifier
        .fillMaxSize()
        .padding(16.dp)) {
        AnimatedContent(
            targetState = dietPlanState,
            transitionSpec = { fadeIn(animationSpec = tween(300)) with fadeOut(animationSpec = tween(300)) },
            label = "diet_plan_state"
        ) { state ->
            when (state) {
                FitnessViewModel.UiState.LOADING -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                FitnessViewModel.UiState.ERROR -> InfoCard("Failed to generate plan.", "Please check your connection and try again.")
                else -> {
                    if (dietPlan.isNullOrBlank()) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 32.dp)) {
                            Text("Your Personalized Diet Plan", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            Text("Ready, ${userProfile?.name}? Tap below to generate a 30-day diet and gym plan tailored to help you lose ${userProfile?.goal} kg.", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(24.dp))
                            Button(onClick = { viewModel.generateDietPlan() }) { Text("Generate My Plan") }
                        }
                    } else {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            MarkdownText(text = dietPlan!!)
                        }
                    }
                }
            }
        }
    }
}


// --- 7. REUSABLE COMPOSABLE WIDGETS ---
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier) {
    val lines = remember(text) { text.lines() }
    Column(modifier = modifier) {
        lines.forEach { line ->
            // More robust regexes
            val boldRegex = """\*\*(.*?)\*\*""".toRegex()
            val italicRegex = """\*(.*?)\*""".toRegex() // Handles single asterisks for italics
            val header1Regex = """^#\s(.*)""".toRegex()
            val header2Regex = """^##\s(.*)""".toRegex()
            val header3Regex = """^###\s(.*)""".toRegex()
            val listItemRegex = """^[\*\-]\s(.*)""".toRegex()
            val blockquoteRegex = """^>\s(.*)""".toRegex()
            val horizontalRuleRegex = """^---$|^\*\*\*$""".toRegex()


            when {
                horizontalRuleRegex.matches(line) -> {
                    Divider(modifier = Modifier.padding(vertical = 16.dp), thickness = 2.dp, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
                }
                header1Regex.matches(line) -> {
                    val match = header1Regex.find(line)!!
                    Text(match.groupValues[1], style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
                }
                header2Regex.matches(line) -> {
                    val match = header2Regex.find(line)!!
                    Text(match.groupValues[1], style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                }
                header3Regex.matches(line) -> {
                    val match = header3Regex.find(line)!!
                    Text(match.groupValues[1], style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                }
                blockquoteRegex.matches(line) -> {
                    val match = blockquoteRegex.find(line)!!
                    Box(modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(8.dp))
                        .padding(start = 8.dp)
                    ) {
                        Box(modifier = Modifier
                            .matchParentSize()
                            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp))
                            .width(4.dp))
                        Text(
                            text = match.groupValues[1],
                            style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic),
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
                listItemRegex.matches(line) -> {
                    val match = listItemRegex.find(line)!!
                    Row(modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp)) {
                        Text("• ", modifier = Modifier.padding(end = 8.dp), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        Text(match.groupValues[1], style = MaterialTheme.typography.bodyLarge)
                    }
                }
                line.isBlank() -> Spacer(Modifier.height(8.dp))
                else -> {
                    val annotatedString = buildAnnotatedString {
                        var lastIndex = 0
                        // Process bold first, then italics
                        val allMatches = (boldRegex.findAll(line).map { it to "bold" } + italicRegex.findAll(line).map { it to "italic" })
                            .sortedBy { it.first.range.first }

                        allMatches.forEach { (match, type) ->
                            if (match.range.first > lastIndex) append(line.substring(lastIndex, match.range.first))

                            val style = if (type == "bold") SpanStyle(fontWeight = FontWeight.Bold)
                            else SpanStyle(fontStyle = FontStyle.Italic)

                            withStyle(style) { append(match.groupValues[1]) }
                            lastIndex = match.range.last + 1
                        }

                        if (lastIndex < line.length) append(line.substring(lastIndex))
                    }
                    Text(annotatedString, style = MaterialTheme.typography.bodyLarge, lineHeight = 24.sp, modifier = Modifier.padding(vertical = 2.dp))
                }
            }
        }
    }
}

@Composable
fun ExerciseCard(exercise: Exercise, onAddToWorkout: (Exercise) -> Unit, modifier: Modifier = Modifier) {
    var isExpanded by remember { mutableStateOf(false) }
    val rotationAngle by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        label = "icon_rotation"
    )

    ElevatedCard(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(), // Smoothly animates size changes
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        onClick = { isExpanded = !isExpanded }
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(exercise.name?.capitalizeWords() ?: "N/A", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            InfoRow("Muscle", exercise.muscle?.capitalizeWords() ?: "N/A")
            Spacer(Modifier.height(4.dp))
            InfoRow("Equipment", exercise.equipment?.capitalizeWords() ?: "N/A")
            Spacer(Modifier.height(4.dp))
            InfoRow("Difficulty", exercise.difficulty?.capitalizeWords() ?: "N/A")

            AnimatedVisibility(visible = isExpanded) {
                Column {
                    Divider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                    Text("Instructions", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(exercise.instructions ?: "No instructions available.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 22.sp)
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { isExpanded = !isExpanded }) {
                    Text(if (isExpanded) "Show Less" else "Show More")
                    Icon(Icons.Default.ExpandMore, "Expand", modifier = Modifier.rotate(rotationAngle))
                }
                Button(onClick = { onAddToWorkout(exercise) }) {
                    Icon(Icons.Filled.Add, "Add to Workout", Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                    Text("Add")
                }
            }
        }
    }
}

@Composable
fun WorkoutItemCard(exercise: Exercise, isCompleted: Boolean, onCheckChanged: () -> Unit, onRemoveClick: () -> Unit, modifier: Modifier = Modifier) {
    val cardAlpha by animateFloatAsState(if (isCompleted) 0.6f else 1f, label = "alpha_anim")
    val cardElevation by animateDpAsState(if (isCompleted) 1.dp else 4.dp, label = "elevation_anim")

    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        //elevation = CardDefaults.cardElevation(defaultElevation = cardElevation)
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .alpha(cardAlpha),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = isCompleted, onCheckedChange = { onCheckChanged() })
            Column(modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp)) {
                Text(exercise.name?.capitalizeWords() ?: "N/A", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, textDecoration = if (isCompleted) TextDecoration.LineThrough else TextDecoration.None)
                Spacer(Modifier.height(4.dp))
                Text("Muscle: ${exercise.muscle?.capitalizeWords() ?: "N/A"}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onRemoveClick) {
                Icon(Icons.Default.Delete, "Remove exercise", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
fun FoodItemCard(foodItem: FoodItem, onCheckChanged: () -> Unit, onRemoveClick: () -> Unit, modifier: Modifier = Modifier) {
    val cardAlpha by animateFloatAsState(if (foodItem.isEaten) 0.6f else 1f, label = "food_alpha_anim")
    val cardElevation by animateDpAsState(if (foodItem.isEaten) 1.dp else 4.dp, label = "food_elevation_anim")

    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
       // elevation = CardDefaults.cardElevation(defaultElevation = cardElevation)
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .alpha(cardAlpha),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = foodItem.isEaten, onCheckedChange = { onCheckChanged() })
            Column(modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp)) {
                Text(foodItem.name.capitalizeWords(), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, textDecoration = if (foodItem.isEaten) TextDecoration.LineThrough else TextDecoration.None)
                Spacer(Modifier.height(4.dp))
                Text("${foodItem.calories} kcal", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onRemoveClick) {
                Icon(Icons.Default.Delete, "Remove food item", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Dropdown(label: String, items: List<String>, selectedItem: String, onItemSelected: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded, onExpandedChange = { expanded = !expanded }) {
        OutlinedTextField(value = if (selectedItem.isNotBlank()) selectedItem.capitalizeWords() else "", onValueChange = {}, readOnly = true, label = { Text(label) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) }, modifier = Modifier
            .menuAnchor()
            .fillMaxWidth(), shape = RoundedCornerShape(16.dp))
        ExposedDropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("Any", color = Color.Gray) }, onClick = {
                onItemSelected("")
                expanded = false
            })
            items.forEach { item ->
                DropdownMenuItem(text = { Text(item.capitalizeWords()) }, onClick = {
                    onItemSelected(item)
                    expanded = false
                })
            }
        }
    }
}

@Composable
fun InfoRow(label: String, value: String) {
    Row {
        Text("$label: ", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun InfoCard(title: String, subtitle: String) {
    Box(modifier = Modifier
        .fillMaxSize()
        .padding(horizontal = 24.dp, vertical = 32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(Icons.Outlined.Face, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
            Text(title, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(subtitle, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

fun String.capitalizeWords(): String = split(" ").joinToString(" ") { it.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() } }.replace("_", " ")

