
package com.getoraplay.store

import android.app.DownloadManager
import android.content.Intent
import android.os.Environment
import android.provider.Settings
import kotlinx.coroutines.delay
import android.Manifest
import android.content.pm.PackageManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import android.os.Bundle
import android.view.View
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.rememberAsyncImagePainter
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.messaging.FirebaseMessaging

private const val DEVELOPER_EMAIL = "a46074169@gmail.com"

private val Background = Color(0xFF090812)
private val SurfaceColor = Color(0xFF171425)
private val Purple = Color(0xFF9B5CFF)
private val BrightPurple = Color(0xFFBD8BFF)
private val MainText = Color.White
private val SecondaryText = Color(0xFFAAA5BC)
private val FieldBackground = Color(0xFF100E1B)

private val NeonBrush = Brush.horizontalGradient(
    listOf(Color(0xFF7540FF), Color(0xFFB05CFF), Color(0xFF713BFF))
)


data class StoreApp(
    val packageName: String = "",
    val name: String = "",
    val description: String = "",
    val iconUrl: String = "",
    val apkUrl: String = "",
    val latestVersionName: String = "",
    val latestVersionCode: Long = 0L,
    val releaseNotes: String = "",
    val isPublished: Boolean = false
)

data class UserProfile(
    val name: String = "",
    val surname: String = "",
    val about: String = "",
    val email: String = "",
    val avatarUrl: String = ""
)

class MainActivity : ComponentActivity() {
    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )

        setContent {
            GETORAPLAYTheme {
                SetupPushNotifications()
                AuthGate()
            }
        }
    }
}

@Composable
fun SetupPushNotifications() {
    val context = LocalContext.current

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        // Если пользователь отказал, приложение продолжит работать.
    }

    LaunchedEffect(Unit) {
        // Подписываем приложение на уведомления магазина.
        FirebaseMessaging.getInstance()
            .subscribeToTopic("getora_play_updates")

        // На Android 13 и новее запрашиваем разрешение.
        if (android.os.Build.VERSION.SDK_INT >=
            android.os.Build.VERSION_CODES.TIRAMISU
        ) {
            val permissionGranted =
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED

            val preferences = context.getSharedPreferences(
                "getora_notification_settings",
                android.content.Context.MODE_PRIVATE
            )

            val alreadyAsked = preferences.getBoolean(
                "permission_asked",
                false
            )

            if (!permissionGranted && !alreadyAsked) {
                preferences.edit()
                    .putBoolean("permission_asked", true)
                    .apply()

                permissionLauncher.launch(
                    Manifest.permission.POST_NOTIFICATIONS
                )
            }
        }
    }
}

@Composable
fun GETORAPLAYTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Background,
            surface = SurfaceColor,
            primary = Purple
        ),
        content = content
    )
}

// ----------------------------------------------------
// АВТОРИЗАЦИЯ И ПРОВЕРКА ПРОФИЛЯ
// ----------------------------------------------------

@Composable
fun AuthGate() {
    val auth = remember { FirebaseAuth.getInstance() }
    var currentUser by remember { mutableStateOf(auth.currentUser) }

    if (currentUser == null) {
        AuthScreen {
            currentUser = auth.currentUser
        }
    } else {
        ProfileGate(
            user = currentUser!!,
            onSignOut = {
                auth.signOut()
                currentUser = null
            }
        )
    }
}

@Composable
fun ProfileGate(
    user: FirebaseUser,
    onSignOut: () -> Unit
) {
    val db = remember { FirebaseFirestore.getInstance() }
    val document = remember(user.uid) {
        db.collection("getoraPlayProfiles").document(user.uid)
    }

    var profile by remember(user.uid) {
        mutableStateOf<UserProfile?>(null)
    }
    var loading by remember(user.uid) {
        mutableStateOf(true)
    }
    var profileExists by remember(user.uid) {
        mutableStateOf(false)
    }
    var loadError by remember(user.uid) {
        mutableStateOf("")
    }

    DisposableEffect(user.uid) {
        val registration = document.addSnapshotListener { snapshot, error ->
            if (error != null) {
                loadError = error.localizedMessage
                    ?: "Не удалось загрузить профиль."
                loading = false
            } else {
                loadError = ""
                profileExists = snapshot?.exists() == true

                if (profileExists) {
                    profile = UserProfile(
                        name = snapshot?.getString("name") ?: "",
                        surname = snapshot?.getString("surname") ?: "",
                        about = snapshot?.getString("about") ?: "",
                        email = snapshot?.getString("email")
                            ?: user.email.orEmpty(),
                        avatarUrl = snapshot?.getString("avatarUrl") ?: ""
                    )
                } else {
                    profile = null
                }

                loading = false
            }
        }

        onDispose {
            registration.remove()
        }
    }

    when {
        loading -> {
            Box(
                Modifier.fillMaxSize().background(Background),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = BrightPurple)
            }
        }

        loadError.isNotBlank() -> {
            Box(
                Modifier.fillMaxSize().background(Background).padding(25.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "Не удалось загрузить профиль",
                        color = MainText,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        loadError,
                        color = SecondaryText,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = onSignOut,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Purple
                        )
                    ) {
                        Text("Выйти")
                    }
                }
            }
        }

        !profileExists || profile == null -> {
            ProfileEditorScreen(
                user = user,
                initialProfile = null,
                isFirstSetup = true,
                onBack = null,
                onSaved = { }
            )
        }

        else -> {
            StoreScreen(
                user = user,
                profile = profile!!,
                onSignOut = onSignOut
            )
        }
    }
}

// ----------------------------------------------------
// ЭКРАН ВХОДА И РЕГИСТРАЦИИ
// ----------------------------------------------------

@Composable
fun AuthScreen(onAuthSuccess: () -> Unit) {
    val auth = remember { FirebaseAuth.getInstance() }

    var isLogin by remember { mutableStateOf(true) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }

    val scrollState = rememberScrollState()

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                listOf(Color(0xFF17102B), Background, Color(0xFF100B20))
            )
        )
    ) {
        Box(
            Modifier.size(360.dp).align(Alignment.TopCenter)
                .offset(y = (-210).dp)
                .background(
                    Brush.radialGradient(
                        listOf(
                            Color(0xAA9B5CFF),
                            Color(0x337B36FF),
                            Color.Transparent
                        )
                    ),
                    CircleShape
                )
        )

        Column(
            Modifier.fillMaxSize()
                .verticalScroll(scrollState)
                .imePadding()
                .padding(horizontal = 23.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Spacer(Modifier.height(24.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "GETORA",
                    color = Color.White,
                    fontSize = 35.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.5.sp
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    "PLAY",
                    fontSize = 35.sp,
                    fontWeight = FontWeight.Black,
                    style = TextStyle(brush = NeonBrush)
                )
            }

            Spacer(Modifier.height(8.dp))
            Text(
                "ТВОЯ ПЛАТФОРМА ПРИЛОЖЕНИЙ",
                color = Color(0xFFAAA0C2),
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.5.sp
            )

            Spacer(Modifier.height(27.dp))
            WelcomeMascot(isLogin)
            Spacer(Modifier.height(25.dp))

            Card(
                Modifier.fillMaxWidth().border(
                    1.dp,
                    Brush.linearGradient(
                        listOf(BrightPurple, Color(0x553F2868), Purple)
                    ),
                    RoundedCornerShape(28.dp)
                ),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(
                    containerColor = Color(0xF2191625)
                ),
                elevation = CardDefaults.cardElevation(18.dp)
            ) {
                Column(Modifier.fillMaxWidth().padding(23.dp)) {
                    Text(
                        if (isLogin) "СНОВА РАДЫ ТЕБЯ ВИДЕТЬ"
                        else "СОЗДАЙ СВОЙ АККАУНТ",
                        color = BrightPurple,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.8.sp
                    )

                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (isLogin) "Добро пожаловать!"
                        else "Начнём знакомство?",
                        color = Color.White,
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (isLogin) "Введи данные своего аккаунта."
                        else "Заполни данные, чтобы присоединиться к GETORA PLAY.",
                        color = SecondaryText,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )

                    Spacer(Modifier.height(23.dp))
                    AuthPremiumLabel("ЭЛЕКТРОННАЯ ПОЧТА")
                    Spacer(Modifier.height(8.dp))

                    OutlinedTextField(
                        value = email,
                        onValueChange = {
                            email = it
                            errorMessage = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = {
                            Text("example@mail.com", color = Color(0xFF777184))
                        },
                        leadingIcon = {
                            Text("✉", color = BrightPurple, fontSize = 19.sp)
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email
                        ),
                        shape = RoundedCornerShape(16.dp),
                        colors = authFieldColors()
                    )

                    Spacer(Modifier.height(17.dp))
                    AuthPremiumLabel("ПАРОЛЬ")
                    Spacer(Modifier.height(8.dp))

                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            errorMessage = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = {
                            Text("Введи пароль", color = Color(0xFF777184))
                        },
                        leadingIcon = {
                            Text("◆", color = BrightPurple, fontSize = 17.sp)
                        },
                        visualTransformation = if (passwordVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    passwordVisible = !passwordVisible
                                }
                            ) {
                                Icon(
                                    if (passwordVisible) {
                                        Icons.Default.Visibility
                                    } else {
                                        Icons.Default.VisibilityOff
                                    },
                                    contentDescription = "Показать или скрыть пароль",
                                    tint = BrightPurple
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password
                        ),
                        shape = RoundedCornerShape(16.dp),
                        colors = authFieldColors()
                    )

                    AnimatedVisibility(!isLogin) {
                        Column {
                            Spacer(Modifier.height(17.dp))
                            AuthPremiumLabel("ПОВТОРИ ПАРОЛЬ")
                            Spacer(Modifier.height(8.dp))

                            OutlinedTextField(
                                value = confirmPassword,
                                onValueChange = {
                                    confirmPassword = it
                                    errorMessage = ""
                                },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                placeholder = {
                                    Text(
                                        "Повтори пароль",
                                        color = Color(0xFF777184)
                                    )
                                },
                                leadingIcon = {
                                    Text("◆", color = BrightPurple, fontSize = 17.sp)
                                },
                                visualTransformation =
                                    PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Password
                                ),
                                shape = RoundedCornerShape(16.dp),
                                colors = authFieldColors()
                            )
                        }
                    }

                    Spacer(Modifier.height(18.dp))

                    AnimatedVisibility(errorMessage.isNotEmpty()) {
                        Text(
                            errorMessage,
                            color = Color(0xFFFF7C91),
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    Box(
                        Modifier.fillMaxWidth().height(57.dp)
                            .shadow(17.dp, RoundedCornerShape(17.dp))
                            .clip(RoundedCornerShape(17.dp))
                            .background(NeonBrush)
                            .clickable(enabled = !loading) {
                                val cleanEmail = email.trim()

                                if (cleanEmail.isEmpty() || password.isEmpty()) {
                                    errorMessage =
                                        "Заполни электронную почту и пароль."
                                    return@clickable
                                }

                                if (!android.util.Patterns.EMAIL_ADDRESS
                                        .matcher(cleanEmail).matches()
                                ) {
                                    errorMessage =
                                        "Введи корректную электронную почту."
                                    return@clickable
                                }

                                if (password.length < 6) {
                                    errorMessage =
                                        "Пароль должен содержать минимум 6 символов."
                                    return@clickable
                                }

                                if (!isLogin && password != confirmPassword) {
                                    errorMessage =
                                        "Пароли не совпадают. Проверь их."
                                    return@clickable
                                }

                                loading = true
                                errorMessage = ""

                                val task = if (isLogin) {
                                    auth.signInWithEmailAndPassword(
                                        cleanEmail,
                                        password
                                    )
                                } else {
                                    auth.createUserWithEmailAndPassword(
                                        cleanEmail,
                                        password
                                    )
                                }

                                task.addOnCompleteListener { result ->
                                    loading = false

                                    if (result.isSuccessful) {
                                        onAuthSuccess()
                                    } else {
                                        val exception = result.exception
                                        val errorCode =
                                            (exception as? com.google.firebase.auth.FirebaseAuthException)
                                                ?.errorCode ?: "UNKNOWN"

                                        val projectId = auth.app.options.projectId
                                            ?: "UNKNOWN"

                                        errorMessage = when (errorCode) {
                                            "ERROR_INVALID_CREDENTIAL" ->
                                                "Firebase отклонил данные входа. Проверь электронную почту и пароль."

                                            "ERROR_WRONG_PASSWORD" ->
                                                "Неверный пароль."

                                            "ERROR_USER_NOT_FOUND" ->
                                                "Аккаунт не найден в Firebase."

                                            "ERROR_INVALID_EMAIL" ->
                                                "Неверный формат электронной почты."

                                            "ERROR_USER_DISABLED" ->
                                                "Этот аккаунт отключён."

                                            "ERROR_TOO_MANY_REQUESTS" ->
                                                "Слишком много попыток. Попробуй позже."

                                            else ->
                                                "Ошибка авторизации: $errorCode\n" +
                                                        (exception?.localizedMessage
                                                            ?: "Нет описания ошибки")
                                        }

                                        errorMessage += "\nFirebase project: $projectId"
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (loading) {
                            CircularProgressIndicator(
                                Modifier.size(23.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(
                                if (isLogin) "ВОЙТИ В АККАУНТ"
                                else "СОЗДАТЬ АККАУНТ",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.1.sp
                            )
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (isLogin) "Впервые здесь?"
                            else "Уже есть аккаунт?",
                            color = SecondaryText,
                            fontSize = 12.sp
                        )

                        Spacer(Modifier.width(6.dp))

                        Text(
                            if (isLogin) "Регистрация" else "Войти",
                            color = BrightPurple,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable {
                                isLogin = !isLogin
                                errorMessage = ""
                                confirmPassword = ""
                                passwordVisible = false
                            }
                        )
                    }
                }
            }

            Spacer(Modifier.height(23.dp))
            Text(
                "SECURE ACCOUNT • GETORA PLAY",
                color = Color(0xFF716982),
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp
            )
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
fun AuthPremiumLabel(text: String) {
    Text(
        text,
        color = Color(0xFFB7ADC9),
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.2.sp
    )
}

@Composable
fun WelcomeMascot(isLogin: Boolean) {
    val transition = rememberInfiniteTransition(label = "mascotFloat")

    val floatY by transition.animateFloat(
        initialValue = 0f,
        targetValue = -5f,
        animationSpec = infiniteRepeatable(
            tween(2200, easing = FastOutSlowInEasing),
            RepeatMode.Reverse
        ),
        label = "floatY"
    )

    Box(
        Modifier.fillMaxWidth().height(185.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(145.dp).offset(y = floatY.dp)
                .background(
                    Brush.radialGradient(
                        listOf(Color(0x557B36FF), Color.Transparent)
                    ),
                    CircleShape
                )
        )

        Box(
            Modifier.align(Alignment.TopCenter)
                .offset(y = 73.dp + floatY.dp)
                .size(74.dp, 100.dp)
                .shadow(15.dp, RoundedCornerShape(30.dp))
                .clip(RoundedCornerShape(30.dp))
                .background(NeonBrush)
        )

        Box(
            Modifier.align(Alignment.TopCenter)
                .offset(y = 22.dp + floatY.dp)
                .size(58.dp)
                .shadow(12.dp, CircleShape)
                .background(Color(0xFFFFD5BE), CircleShape)
        ) {
            Box(
                Modifier.align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(21.dp)
                    .clip(
                        RoundedCornerShape(
                            topStart = 30.dp,
                            topEnd = 30.dp,
                            bottomStart = 12.dp,
                            bottomEnd = 12.dp
                        )
                    )
                    .background(Color(0xFF30233E))
            )

            Row(
                Modifier.align(Alignment.Center).offset(y = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(15.dp)
            ) {
                repeat(2) {
                    Box(
                        Modifier.size(4.dp)
                            .background(Color(0xFF30233E), CircleShape)
                    )
                }
            }

            Text(
                "⌣",
                Modifier.align(Alignment.Center).offset(y = 14.dp),
                color = Color(0xFF8C5260),
                fontSize = 16.sp
            )
        }

        Box(
            Modifier.fillMaxWidth(0.91f)
                .height(86.dp)
                .align(Alignment.Center)
                .offset(y = 17.dp)
                .shadow(22.dp, RoundedCornerShape(21.dp))
                .clip(RoundedCornerShape(21.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color(0xFF35204F),
                            Color(0xFF171126),
                            Color(0xFF302047)
                        )
                    )
                )
                .border(1.5.dp, NeonBrush, RoundedCornerShape(21.dp))
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                if (isLogin) "С возвращением!"
                else "Добро пожаловать\nна регистрацию!",
                color = Color.White,
                fontSize = if (isLogin) 19.sp else 16.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                lineHeight = 22.sp
            )
        }
    }
}

@Composable
fun authFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Purple,
    unfocusedBorderColor = Color(0xFF393348),
    focusedLabelColor = BrightPurple,
    unfocusedLabelColor = SecondaryText,
    focusedTextColor = MainText,
    unfocusedTextColor = MainText,
    cursorColor = BrightPurple,
    focusedContainerColor = FieldBackground,
    unfocusedContainerColor = FieldBackground
)

// ----------------------------------------------------
// ГЛАВНЫЙ ЭКРАН МАГАЗИНА
// ----------------------------------------------------

@Composable
fun StoreScreen(
    user: FirebaseUser,
    profile: UserProfile,
    onSignOut: () -> Unit
) {
    var page by remember { mutableStateOf("home") }
    var selectedTab by remember { mutableIntStateOf(0) }
    var searchText by remember { mutableStateOf("") }
    var selectedApp by remember { mutableStateOf<StoreApp?>(null) }
    var showSignOutDialog by remember { mutableStateOf(false) }

    var apps by remember { mutableStateOf<List<StoreApp>>(emptyList()) }
    var loadingApps by remember { mutableStateOf(true) }
    var appsError by remember { mutableStateOf("") }
    var games by remember { mutableStateOf<List<StoreApp>>(emptyList()) }
    var loadingGames by remember { mutableStateOf(true) }
    var gamesError by remember { mutableStateOf("") }

    val db = remember { FirebaseFirestore.getInstance() }

    DisposableEffect(user.uid) {
        val appsRegistration = db.collection("apps")
            .whereEqualTo("isPublished", true)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    appsError = error.localizedMessage ?: "Не удалось загрузить каталог."
                    loadingApps = false
                } else {
                    appsError = ""
                    apps = snapshot?.documents.orEmpty().mapNotNull { doc ->
                        val packageName = doc.getString("packageName").orEmpty()
                        val name = doc.getString("name").orEmpty()
                        if (packageName.isBlank() || name.isBlank()) null else StoreApp(
                            packageName = packageName, name = name,
                            description = doc.getString("description").orEmpty(),
                            iconUrl = doc.getString("iconUrl").orEmpty(),
                            apkUrl = doc.getString("apkUrl").orEmpty(),
                            latestVersionName = doc.getString("latestVersionName").orEmpty(),
                            latestVersionCode = doc.getLong("latestVersionCode") ?: 0L,
                            releaseNotes = doc.getString("releaseNotes").orEmpty(),
                            isPublished = doc.getBoolean("isPublished") ?: false
                        )
                    }.sortedBy { it.name.lowercase() }
                    loadingApps = false
                }
            }

        val gamesRegistration = db.collection("games")
            .whereEqualTo("isPublished", true)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    gamesError = error.localizedMessage ?: "Не удалось загрузить каталог игр."
                    loadingGames = false
                } else {
                    gamesError = ""
                    games = snapshot?.documents.orEmpty().mapNotNull { doc ->
                        val packageName = doc.getString("packageName").orEmpty()
                        val name = doc.getString("name").orEmpty()
                        if (packageName.isBlank() || name.isBlank()) null else StoreApp(
                            packageName = packageName, name = name,
                            description = doc.getString("description").orEmpty(),
                            iconUrl = doc.getString("iconUrl").orEmpty(),
                            apkUrl = doc.getString("apkUrl").orEmpty(),
                            latestVersionName = doc.getString("latestVersionName").orEmpty(),
                            latestVersionCode = doc.getLong("latestVersionCode") ?: 0L,
                            releaseNotes = doc.getString("releaseNotes").orEmpty(),
                            isPublished = doc.getBoolean("isPublished") ?: false
                        )
                    }.sortedBy { it.name.lowercase() }
                    loadingGames = false
                }
            }

        onDispose {
            appsRegistration.remove()
            gamesRegistration.remove()
        }
    }

    BackHandler(enabled = selectedApp != null || page != "home") {
        if (selectedApp != null) {
            selectedApp = null
        } else {
            page = "home"
        }
    }

    Surface(Modifier.fillMaxSize(), color = Background) {
        when {
            page == "account" -> {
                AccountScreen(
                    user = user,
                    profile = profile,
                    onBack = { page = "home" },
                    onSignOut = { showSignOutDialog = true }
                )
            }

            page == "library" -> {
                LibraryScreen(
                    apps = apps,
                    games = games,
                    onBack = { page = "home" }
                )
            }

            page == "developer" && user.email.equals(DEVELOPER_EMAIL, ignoreCase = true) -> {
                DeveloperCabinetScreen(user = user, onBack = { page = "home" })
            }

            selectedApp != null -> {
                AppDetailsScreen(
                    app = selectedApp!!,
                    onBack = { selectedApp = null }
                )
            }

            else -> {
                StoreHomeScreen(
                    selectedTab = selectedTab,
                    onTabSelected = { selectedTab = it },
                    searchText = searchText,
                    onSearchChange = { searchText = it },
                    apps = apps,
                    loadingApps = loadingApps,
                    appsError = appsError,
                    games = games,
                    loadingGames = loadingGames,
                    gamesError = gamesError,
                    onAppClick = { selectedApp = it },
                    profile = profile,
                    onLibrary = { page = "library" },
                    onDeveloper = { page = "developer" },
                    isDeveloper = user.email.equals(DEVELOPER_EMAIL, ignoreCase = true),
                    onAccount = { page = "account" }
                )
            }
        }
    }

    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutDialog = false },
            title = { Text("Выйти из аккаунта?") },
            text = { Text("Ты действительно хочешь выйти из своего аккаунта?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutDialog = false
                        onSignOut()
                    }
                ) { Text("Подтвердить", color = BrightPurple) }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutDialog = false }) {
                    Text("Отменить", color = SecondaryText)
                }
            },
            containerColor = SurfaceColor,
            titleContentColor = MainText,
            textContentColor = SecondaryText
        )
    }
}

@Composable
fun StoreHomeScreen(
    selectedTab: Int,
    onTabSelected: (Int) -> Unit,
    searchText: String,
    onSearchChange: (String) -> Unit,
    apps: List<StoreApp>,
    loadingApps: Boolean,
    appsError: String,
    games: List<StoreApp>,
    loadingGames: Boolean,
    gamesError: String,
    onAppClick: (StoreApp) -> Unit,
    profile: UserProfile,
    onLibrary: () -> Unit,
    onDeveloper: () -> Unit,
    isDeveloper: Boolean,
    onAccount: () -> Unit
 ) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
        ) {
            Spacer(Modifier.height(22.dp))
            Text(
                "GETORA PLAY",
                color = MainText,
                fontSize = 25.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(20.dp))
            SearchField(searchText, onSearchChange)
            Spacer(Modifier.height(16.dp))
            StoreTabs(selectedTab, onTabSelected)
            Spacer(Modifier.height(20.dp))

            when (selectedTab) {
                0 -> {
                    when {
                        loadingApps -> {
                            Box(
                                Modifier.fillMaxWidth().padding(top = 65.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = BrightPurple)
                            }
                        }

                        appsError.isNotBlank() -> {
                            EmptyState("Ошибка загрузки каталога: $appsError")
                        }

                        else -> {
                            val filteredApps = apps.filter { app ->
                                searchText.isBlank() ||
                                        app.name.contains(searchText, ignoreCase = true) ||
                                        app.description.contains(searchText, ignoreCase = true) ||
                                        app.packageName.contains(searchText, ignoreCase = true)
                            }

                            if (filteredApps.isEmpty()) {
                                EmptyState(
                                    if (searchText.isBlank()) "Пока нет опубликованных приложений"
                                    else "Ничего не найдено"
                                )
                            } else {
                                Text(
                                    "${filteredApps.size} приложений",
                                    color = SecondaryText,
                                    fontSize = 13.sp
                                )
                                Spacer(Modifier.height(10.dp))

                                filteredApps.forEachIndexed { index, app ->
                                    Row(
                                        Modifier.fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable { onAppClick(app) }
                                            .padding(vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "${index + 1}",
                                            color = SecondaryText,
                                            fontSize = 13.sp,
                                            modifier = Modifier.width(27.dp)
                                        )
                                        StoreAppIcon(app, 46)
                                        Spacer(Modifier.width(11.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(app.name, color = MainText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                            Spacer(Modifier.height(3.dp))
                                            val installed = remember(app.packageName) {
                                                isStorePackageInstalled(context, app.packageName)
                                            }
                                            Text(
                                                if (installed) "Установлено" else "Установить",
                                                color = if (installed) Color(0xFF76D99A) else BrightPurple,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                        Icon(
                                            Icons.Default.ChevronRight,
                                            contentDescription = "Открыть",
                                            tint = SecondaryText
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    when {
                        loadingGames -> {
                            Box(Modifier.fillMaxWidth().padding(top = 65.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = BrightPurple)
                            }
                        }
                        gamesError.isNotBlank() -> EmptyState("Ошибка загрузки игр: $gamesError")
                        else -> {
                            val filteredGames = games.filter { game ->
                                searchText.isBlank() ||
                                    game.name.contains(searchText, ignoreCase = true) ||
                                    game.description.contains(searchText, ignoreCase = true) ||
                                    game.packageName.contains(searchText, ignoreCase = true)
                            }
                            if (filteredGames.isEmpty()) {
                                EmptyState(if (searchText.isBlank()) "Пока нет опубликованных игр" else "Ничего не найдено")
                            } else {
                                Text("${filteredGames.size} игр", color = SecondaryText, fontSize = 13.sp)
                                Spacer(Modifier.height(10.dp))
                                filteredGames.forEachIndexed { index, game ->
                                    Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                            .clickable { onAppClick(game) }.padding(vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("${index + 1}", color = SecondaryText, fontSize = 13.sp, modifier = Modifier.width(27.dp))
                                        StoreAppIcon(game, 46)
                                        Spacer(Modifier.width(11.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(game.name, color = MainText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                            Spacer(Modifier.height(3.dp))
                                            val installed = remember(game.packageName) {
                                                isStorePackageInstalled(context, game.packageName)
                                            }
                                            Text(
                                                if (installed) "Установлено" else "Установить",
                                                color = if (installed) Color(0xFF76D99A) else BrightPurple,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                        Icon(Icons.Default.ChevronRight, contentDescription = "Открыть игру", tint = SecondaryText)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        BottomNavigationBar(
            profile = profile,
            onHome = { },
            onLibrary = onLibrary,
            onDeveloper = onDeveloper,
            isDeveloper = isDeveloper,
            onAccount = onAccount
        )
    }
}

private fun isStorePackageInstalled(context: Context, packageName: String): Boolean {
    if (packageName.isBlank()) return false
    return try {
        context.packageManager.getPackageInfo(packageName, 0)
        true
    } catch (_: Exception) {
        false
    }
}

@Composable
fun StoreAppIcon(app: StoreApp, size: Int) {
    if (app.iconUrl.isNotBlank()) {
        Image(
            painter = rememberAsyncImagePainter(app.iconUrl),
            contentDescription = app.name,
            modifier = Modifier.size(size.dp).clip(RoundedCornerShape(14.dp)),
            contentScale = ContentScale.Crop
        )
    } else if (app.packageName == "com.example.novyra") {
        NovyraIcon(size)
    } else {
        Box(
            Modifier.size(size.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(SurfaceColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Android,
                contentDescription = app.name,
                tint = BrightPurple,
                modifier = Modifier.size((size * 0.58f).dp)
            )
        }
    }
}

@Composable
fun BottomNavigationBar(
    profile: UserProfile,
    onHome: () -> Unit,
    onLibrary: () -> Unit,
    onDeveloper: () -> Unit,
    isDeveloper: Boolean,
    onAccount: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth()
            .background(Color(0xFF100E1B))
            .navigationBarsPadding()
            .padding(horizontal = 15.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically
    ) {
        NavigationItem(Icons.Default.Home, "Главная", onHome)
        NavigationItem(Icons.Default.MenuBook, "Библиотека", onLibrary)
        if (isDeveloper) {
            NavigationItem(Icons.Default.Code, "Разработчик", onDeveloper)
        }

        Column(
            Modifier.clip(RoundedCornerShape(14.dp))
                .clickable { onAccount() }
                .padding(horizontal = 12.dp, vertical = 3.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AvatarView(profile, 29)
            Spacer(Modifier.height(3.dp))
            Text("Аккаунт", color = SecondaryText, fontSize = 10.sp)
        }
    }
}

@Composable
fun NavigationItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        Modifier.clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = BrightPurple,
            modifier = Modifier.size(23.dp)
        )
        Spacer(Modifier.height(3.dp))
        Text(label, color = SecondaryText, fontSize = 10.sp)
    }
}

@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit
) {
    Row(
        Modifier.fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(SurfaceColor)
            .padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("⌕", color = SecondaryText, fontSize = 25.sp)
        Spacer(Modifier.width(10.dp))

        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = MainText, fontSize = 14.sp),
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) {
                        Text(
                            "Поиск приложений и игр",
                            color = SecondaryText,
                            fontSize = 14.sp
                        )
                    }
                    inner()
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun StoreTabs(
    selectedTab: Int,
    onTabSelected: (Int) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val tabWidth = maxWidth / 2
        val offset by animateDpAsState(
            tabWidth * selectedTab,
            label = "tabIndicator"
        )

        Column {
            Row(Modifier.fillMaxWidth()) {
                StoreTab(
                    "Приложения",
                    selectedTab == 0,
                    { onTabSelected(0) },
                    Modifier.weight(1f)
                )
                StoreTab(
                    "Игры",
                    selectedTab == 1,
                    { onTabSelected(1) },
                    Modifier.weight(1f)
                )
            }

            Box(
                Modifier.fillMaxWidth()
                    .height(3.dp)
                    .background(Color(0xFF292830))
            ) {
                Box(
                    Modifier.offset(x = offset)
                        .width(tabWidth)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(4.dp))
                        .background(Purple)
                )
            }
        }
    }
}

@Composable
fun StoreTab(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier.height(46.dp).clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            title,
            color = if (selected) MainText else SecondaryText,
            fontSize = 14.sp,
            fontWeight = if (selected) {
                FontWeight.SemiBold
            } else {
                FontWeight.Normal
            }
        )
    }
}

@Composable
fun NovyraIcon(size: Int) {
    Image(
        painter = painterResource(com.getoraplay.store.R.drawable.novyra_icon),
        contentDescription = "Логотип NOVYRA",
        modifier = Modifier.size(size.dp)
            .clip(RoundedCornerShape((size * 0.25f).dp)),
        contentScale = ContentScale.Crop
    )
}

// ----------------------------------------------------
// БИБЛИОТЕКА
// ----------------------------------------------------

@Composable
fun LibraryScreen(
    apps: List<StoreApp>,
    games: List<StoreApp>,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val installedItems = remember(apps, games) {
        (apps + games)
            .distinctBy { it.packageName }
            .filter { isStorePackageInstalled(context, it.packageName) }
            .sortedBy { it.name.lowercase() }
    }

    Column(
        Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        PageHeader("Библиотека", onBack)
        Spacer(Modifier.height(18.dp))

        if (installedItems.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().padding(top = 100.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Default.MenuBook, contentDescription = null, tint = Purple, modifier = Modifier.size(54.dp))
                Spacer(Modifier.height(14.dp))
                Text("Пока пусто", color = MainText, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(7.dp))
                Text(
                    "Установленные приложения и игры появятся здесь.",
                    color = SecondaryText,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            Text("${installedItems.size} установлено", color = SecondaryText, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            installedItems.forEach { item ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StoreAppIcon(item, 46)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.name, color = MainText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text("Установлено", color = Color(0xFF76D99A), fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun PageHeader(
    title: String,
    onBack: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(
                Icons.Default.ArrowBack,
                contentDescription = "Назад",
                tint = MainText
            )
        }

        Spacer(Modifier.width(8.dp))
        Text(
            title,
            color = MainText,
            fontSize = 21.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

// ----------------------------------------------------
// АККАУНТ
// ----------------------------------------------------

@Composable
fun AccountScreen(
    user: FirebaseUser,
    profile: UserProfile,
    onBack: () -> Unit,
    onSignOut: () -> Unit
) {
    var editing by remember { mutableStateOf(false) }

    if (editing) {
        ProfileEditorScreen(
            user = user,
            initialProfile = profile,
            isFirstSetup = false,
            onBack = { editing = false },
            onSaved = { editing = false }
        )
    } else {
        Column(
            Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            PageHeader("Мой аккаунт", onBack)
            Spacer(Modifier.height(30.dp))

            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AvatarView(profile, 112)
                Spacer(Modifier.height(17.dp))

                Text(
                    listOf(profile.name, profile.surname)
                        .filter { it.isNotBlank() }
                        .joinToString(" "),
                    color = MainText,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(Modifier.height(7.dp))
                Text(
                    profile.email,
                    color = SecondaryText,
                    fontSize = 13.sp
                )
            }

            Spacer(Modifier.height(32.dp))

            ProfileInfoCard(
                "Имя",
                profile.name.ifBlank { "Не указано" }
            )
            ProfileInfoCard(
                "Фамилия",
                profile.surname.ifBlank { "Не указана" }
            )
            ProfileInfoCard(
                "О себе",
                profile.about.ifBlank { "Пока ничего не указано" }
            )

            Spacer(Modifier.height(20.dp))

            Button(
                onClick = { editing = true },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Purple
                )
            ) {
                Icon(Icons.Default.Edit, contentDescription = null)
                Spacer(Modifier.width(9.dp))
                Text("Изменить профиль")
            }

            Spacer(Modifier.height(13.dp))

            OutlinedButton(
                onClick = onSignOut,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Color(0xFF74435B)),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = Color(0xFFFF829A)
                )
            ) {
                Icon(Icons.Default.Logout, contentDescription = null)
                Spacer(Modifier.width(9.dp))
                Text("Выйти из аккаунта")
            }

            Spacer(Modifier.height(30.dp))
        }
    }
}

@Composable
fun DeveloperCabinetScreen(
    user: FirebaseUser,
    onBack: () -> Unit
) {
    var showAddApp by remember { mutableStateOf(false) }
    var showUpdateApp by remember { mutableStateOf(false) }
    var showDeleteApp by remember { mutableStateOf(false) }

    if (showAddApp) {
        AddAppScreen(user = user, onBack = { showAddApp = false })
        return
    }

    if (showUpdateApp) {
        UpdateAppScreen(onBack = { showUpdateApp = false })
        return
    }

    if (showDeleteApp) {
        DeleteAppScreen(user = user, onBack = { showDeleteApp = false })
        return
    }

    Column(
        Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        PageHeader("Кабинет разработчика", onBack)
        Spacer(Modifier.height(20.dp))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = { showAddApp = true },
                modifier = Modifier.weight(1f).height(66.dp),
                shape = RoundedCornerShape(15.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Purple),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.height(3.dp))
                    Text("Добавить приложение", fontSize = 11.sp, textAlign = TextAlign.Center)
                }
            }

            OutlinedButton(
                onClick = { showUpdateApp = true },
                modifier = Modifier.weight(1f).height(66.dp),
                shape = RoundedCornerShape(15.dp),
                border = BorderStroke(1.dp, BrightPurple.copy(alpha = 0.75f)),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.SystemUpdateAlt, contentDescription = null)
                    Spacer(Modifier.height(3.dp))
                    Text("Обновить приложение", fontSize = 11.sp, textAlign = TextAlign.Center)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = { showDeleteApp = true },
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(15.dp),
            border = BorderStroke(1.dp, Color(0xFFE45B68)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF7884))
        ) {
            Icon(Icons.Default.DeleteOutline, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Удалить приложение")
        }

        Spacer(Modifier.height(24.dp))
        Text(
            "Опубликованные приложения",
            color = MainText,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Пока здесь нет опубликованных приложений. Добавь первое приложение.",
            color = SecondaryText,
            fontSize = 13.sp
        )
        Spacer(Modifier.height(30.dp))
    }
}

@Composable
fun DeleteAppScreen(
    user: FirebaseUser,
    onBack: () -> Unit
) {
    var selectedType by remember { mutableStateOf("app") }
    var apps by remember { mutableStateOf<List<StoreApp>>(emptyList()) }
    var games by remember { mutableStateOf<List<StoreApp>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf(false) }
    var selectedForDelete by remember { mutableStateOf<StoreApp?>(null) }
    var message by remember { mutableStateOf("") }
    val db = remember { FirebaseFirestore.getInstance() }

    DisposableEffect(Unit) {
        val appListener = db.collection("apps").whereEqualTo("isPublished", true)
            .addSnapshotListener { snap, err ->
                if (err != null) error = err.localizedMessage ?: "Ошибка загрузки приложений"
                else apps = snap?.documents.orEmpty().mapNotNull { d ->
                    val pkg = d.getString("packageName").orEmpty()
                    val title = d.getString("name").orEmpty()
                    if (pkg.isBlank() || title.isBlank()) null else StoreApp(
                        packageName = pkg, name = title,
                        description = d.getString("description").orEmpty(),
                        iconUrl = d.getString("iconUrl").orEmpty(),
                        apkUrl = d.getString("apkUrl").orEmpty(),
                        latestVersionName = d.getString("latestVersionName").orEmpty(),
                        latestVersionCode = d.getLong("latestVersionCode") ?: 0L,
                        releaseNotes = d.getString("releaseNotes").orEmpty(),
                        isPublished = true
                    )
                }.sortedBy { it.name.lowercase() }
                loading = false
            }
        val gameListener = db.collection("games").whereEqualTo("isPublished", true)
            .addSnapshotListener { snap, err ->
                if (err != null) error = err.localizedMessage ?: "Ошибка загрузки игр"
                else games = snap?.documents.orEmpty().mapNotNull { d ->
                    val pkg = d.getString("packageName").orEmpty()
                    val title = d.getString("name").orEmpty()
                    if (pkg.isBlank() || title.isBlank()) null else StoreApp(
                        packageName = pkg, name = title,
                        description = d.getString("description").orEmpty(),
                        iconUrl = d.getString("iconUrl").orEmpty(),
                        apkUrl = d.getString("apkUrl").orEmpty(),
                        latestVersionName = d.getString("latestVersionName").orEmpty(),
                        latestVersionCode = d.getLong("latestVersionCode") ?: 0L,
                        releaseNotes = d.getString("releaseNotes").orEmpty(),
                        isPublished = true
                    )
                }.sortedBy { it.name.lowercase() }
                loading = false
            }
        onDispose { appListener.remove(); gameListener.remove() }
    }

    val items = if (selectedType == "app") apps else games

    if (selectedForDelete != null) {
        val target = selectedForDelete!!
        AlertDialog(
            onDismissRequest = { if (!deleting) selectedForDelete = null },
            title = { Text("Удалить публикацию?", color = MainText) },
            text = { Text("«${target.name}» будет удалена из каталога GETORA PLAY и её релиз — из GitHub. Установленные копии на устройствах останутся.", color = SecondaryText) },
            confirmButton = {
                TextButton(enabled = !deleting, onClick = {
                    deleting = true
                    message = ""
                    deleteGetoraListing(user, selectedType, target.packageName) { ok, result ->
                        deleting = false
                        message = result
                        if (ok) selectedForDelete = null
                    }
                }) { Text(if (deleting) "Удаляем…" else "Подтвердить", color = Color(0xFFFF7185)) }
            },
            dismissButton = {
                TextButton(enabled = !deleting, onClick = { selectedForDelete = null }) {
                    Text("Отмена", color = BrightPurple)
                }
            },
            containerColor = SurfaceColor
        )
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        PageHeader("Удалить публикацию", onBack)
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("app" to "Приложения", "game" to "Игры").forEach { (type, label) ->
                val active = selectedType == type
                if (active) Button(onClick = { selectedType = type }, modifier = Modifier.weight(1f)) {
                    Text(label)
                } else OutlinedButton(onClick = { selectedType = type }, modifier = Modifier.weight(1f)) {
                    Text(label)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        if (loading) {
            CircularProgressIndicator(color = BrightPurple)
        } else if (error.isNotBlank()) {
            Text(error, color = Color(0xFFFF829A))
        } else if (items.isEmpty()) {
            Text(if (selectedType == "app") "Опубликованных приложений пока нет." else "Опубликованных игр пока нет.", color = SecondaryText)
        } else {
            items.forEach { item ->
                Card(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceColor),
                    shape = RoundedCornerShape(15.dp)
                ) {
                    Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                        StoreAppIcon(item, 48)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.name, color = MainText, fontWeight = FontWeight.SemiBold)
                            Text(item.packageName, color = SecondaryText, fontSize = 11.sp)
                        }
                        IconButton(onClick = { selectedForDelete = item }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Удалить", tint = Color(0xFFFF7185))
                        }
                    }
                }
            }
        }
        if (message.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(message, color = SecondaryText, fontSize = 13.sp)
        }
    }
}

@Composable
fun UpdateAppScreen(onBack: () -> Unit) {
    var selectedType by remember { mutableStateOf("app") }
    var publishedApps by remember { mutableStateOf<List<StoreApp>>(emptyList()) }
    var publishedGames by remember { mutableStateOf<List<StoreApp>>(emptyList()) }
    var loadingApps by remember { mutableStateOf(true) }
    var loadingGames by remember { mutableStateOf(true) }
    var appsError by remember { mutableStateOf("") }
    var gamesError by remember { mutableStateOf("") }
    var selectedApp by remember { mutableStateOf<StoreApp?>(null) }
    var expanded by remember { mutableStateOf(false) }
    var packageName by remember { mutableStateOf("") }
    var appName by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var versionName by remember { mutableStateOf("") }
    var versionCode by remember { mutableStateOf("") }
    var releaseNotes by remember { mutableStateOf("") }
    var apkUri by remember { mutableStateOf<Uri?>(null) }
    var publishing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var messageIsError by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val db = remember { FirebaseFirestore.getInstance() }

    DisposableEffect(Unit) {
        val appsRegistration = db.collection("apps").whereEqualTo("isPublished", true)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    appsError = error.localizedMessage ?: "Не удалось загрузить приложения."
                    loadingApps = false
                } else {
                    appsError = ""
                    publishedApps = snapshot?.documents.orEmpty().mapNotNull { doc ->
                        val pkg = doc.getString("packageName").orEmpty()
                        val title = doc.getString("name").orEmpty()
                        if (pkg.isBlank() || title.isBlank()) null else StoreApp(
                            packageName = pkg, name = title,
                            description = doc.getString("description").orEmpty(),
                            iconUrl = doc.getString("iconUrl").orEmpty(),
                            apkUrl = doc.getString("apkUrl").orEmpty(),
                            latestVersionName = doc.getString("latestVersionName").orEmpty(),
                            latestVersionCode = doc.getLong("latestVersionCode") ?: 0L,
                            releaseNotes = doc.getString("releaseNotes").orEmpty(),
                            isPublished = true
                        )
                    }.sortedBy { it.name.lowercase() }
                    loadingApps = false
                }
            }
        val gamesRegistration = db.collection("games").whereEqualTo("isPublished", true)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    gamesError = error.localizedMessage ?: "Не удалось загрузить игры."
                    loadingGames = false
                } else {
                    gamesError = ""
                    publishedGames = snapshot?.documents.orEmpty().mapNotNull { doc ->
                        val pkg = doc.getString("packageName").orEmpty()
                        val title = doc.getString("name").orEmpty()
                        if (pkg.isBlank() || title.isBlank()) null else StoreApp(
                            packageName = pkg, name = title,
                            description = doc.getString("description").orEmpty(),
                            iconUrl = doc.getString("iconUrl").orEmpty(),
                            apkUrl = doc.getString("apkUrl").orEmpty(),
                            latestVersionName = doc.getString("latestVersionName").orEmpty(),
                            latestVersionCode = doc.getLong("latestVersionCode") ?: 0L,
                            releaseNotes = doc.getString("releaseNotes").orEmpty(),
                            isPublished = true
                        )
                    }.sortedBy { it.name.lowercase() }
                    loadingGames = false
                }
            }
        onDispose { appsRegistration.remove(); gamesRegistration.remove() }
    }

    val publishedItems = if (selectedType == "app") publishedApps else publishedGames
    val isLoading = if (selectedType == "app") loadingApps else loadingGames
    val loadError = if (selectedType == "app") appsError else gamesError
    val apkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        apkUri = uri
        if (uri != null) try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) { }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        PageHeader("Обновить приложение", onBack)
        Spacer(Modifier.height(18.dp))
        Text("Выбери опубликованную запись. Приложения и игры загружаются из своих каталогов.", color = SecondaryText, fontSize = 13.sp, lineHeight = 19.sp)
        Spacer(Modifier.height(15.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("app" to "Приложения", "game" to "Игры").forEach { (type, label) ->
                val changeType = {
                    selectedType = type
                    selectedApp = null
                    packageName = ""; appName = ""; description = ""
                    versionName = ""; versionCode = ""; releaseNotes = ""; apkUri = null; message = ""
                }
                if (selectedType == type) {
                    Button(onClick = changeType, modifier = Modifier.weight(1f)) { Text(label) }
                } else {
                    OutlinedButton(onClick = changeType, modifier = Modifier.weight(1f)) { Text(label) }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        when {
            isLoading -> Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), color = Purple, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Загружаем каталог…", color = SecondaryText, fontSize = 13.sp)
            }
            loadError.isNotBlank() -> Text(loadError, color = Color(0xFFFF829A), fontSize = 13.sp)
            publishedItems.isEmpty() -> Text(if (selectedType == "app") "Опубликованных приложений пока нет." else "Опубликованных игр пока нет.", color = SecondaryText, fontSize = 13.sp)
            else -> Box {
                OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(13.dp)) {
                    Icon(Icons.Default.Android, contentDescription = null)
                    Spacer(Modifier.width(9.dp))
                    Text(selectedApp?.name ?: if (selectedType == "app") "Выбери приложение" else "Выбери игру", maxLines = 1)
                    Spacer(Modifier.weight(1f))
                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    publishedItems.forEach { item ->
                        DropdownMenuItem(
                            text = { Column { Text(item.name); Text(item.packageName, color = SecondaryText, fontSize = 10.sp) } },
                            onClick = {
                                selectedApp = item
                                packageName = item.packageName
                                appName = item.name
                                description = item.description
                                versionName = ""
                                versionCode = (item.latestVersionCode + 1L).toString()
                                releaseNotes = ""; apkUri = null; message = ""; expanded = false
                            }
                        )
                    }
                }
            }
        }

        if (selectedApp != null) {
            Spacer(Modifier.height(18.dp))
            Text("Данные публикации", color = MainText, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(value = appName, onValueChange = { appName = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Название приложения или игры") }, singleLine = true, shape = RoundedCornerShape(13.dp))
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(value = packageName, onValueChange = { packageName = it.trim() }, modifier = Modifier.fillMaxWidth(), label = { Text("Имя пакета (packageName)") }, placeholder = { Text("например, com.example.myapp") }, singleLine = true, shape = RoundedCornerShape(13.dp))
            Spacer(Modifier.height(6.dp))
            Text("Имя пакета в APK должно совпадать с этим значением, иначе Android не распознает установленное приложение как эту запись.", color = SecondaryText, fontSize = 11.sp, lineHeight = 16.sp)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(value = description, onValueChange = { description = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Описание") }, minLines = 2, shape = RoundedCornerShape(13.dp))

            Spacer(Modifier.height(18.dp))
            Text("Новая версия", color = MainText, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(value = versionName, onValueChange = { versionName = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Название версии") }, placeholder = { Text("Например, 1.0.1") }, singleLine = true, shape = RoundedCornerShape(13.dp))
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(value = versionCode, onValueChange = { versionCode = it.filter(Char::isDigit) }, modifier = Modifier.fillMaxWidth(), label = { Text("Новый versionCode") }, singleLine = true, shape = RoundedCornerShape(13.dp))
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(value = releaseNotes, onValueChange = { releaseNotes = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Что нового в обновлении") }, minLines = 3, shape = RoundedCornerShape(13.dp))
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = { apkPicker.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream")) }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(13.dp)) {
                Icon(Icons.Default.UploadFile, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (apkUri == null) "Выбрать новый APK" else "Новый APK выбран")
            }
            Spacer(Modifier.height(7.dp))
            Text(apkUri?.lastPathSegment ?: "Выбери APK с новой версией", color = SecondaryText, fontSize = 12.sp)

            Spacer(Modifier.height(18.dp))
            Button(
                onClick = {
                    val current = selectedApp
                    val parsedVersionCode = versionCode.toIntOrNull()
                    message = ""
                    when {
                        current == null -> { message = "Сначала выбери запись из каталога."; messageIsError = true }
                        appName.isBlank() -> { message = "Укажи название приложения или игры."; messageIsError = true }
                        !packageName.matches(Regex("[A-Za-z0-9_.-]+")) -> { message = "Проверь имя пакета: латинские буквы, цифры, точка, дефис или подчёркивание."; messageIsError = true }
                        versionName.isBlank() -> { message = "Укажи название новой версии."; messageIsError = true }
                        parsedVersionCode == null || parsedVersionCode.toLong() <= current.latestVersionCode -> { message = "Новый versionCode должен быть больше текущего (${current.latestVersionCode})."; messageIsError = true }
                        apkUri == null -> { message = "Сначала выбери APK-файл."; messageIsError = true }
                        else -> {
                            val signedInUser = FirebaseAuth.getInstance().currentUser
                            if (signedInUser == null) {
                                message = "Сессия аккаунта истекла. Войди снова."
                                messageIsError = true
                            } else {
                                publishing = true
                                message = "Отправляем APK на сервер. Не закрывай экран…"
                                messageIsError = false
                                publishAppToServer(
                                    context = context,
                                    user = signedInUser,
                                    apkUri = apkUri!!,
                                    iconUri = null,
                                    packageName = packageName.trim(),
                                    appName = appName.trim(),
                                    description = description.trim(),
                                    versionName = versionName.trim(),
                                    versionCode = parsedVersionCode,
                                    releaseNotes = releaseNotes.trim(),
                                    listingType = selectedType,
                                    onResult = { success, resultMessage ->
                                        publishing = false
                                        message = resultMessage
                                        messageIsError = !success
                                        if (success) {
                                            selectedApp = null
                                            packageName = ""; appName = ""; description = ""
                                            versionName = ""; versionCode = ""; releaseNotes = ""; apkUri = null
                                        }
                                    },
                                    previousPackageName = current.packageName,
                                    iconUrl = current.iconUrl
                                )
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                enabled = !publishing,
                colors = ButtonDefaults.buttonColors(containerColor = Purple),
                shape = RoundedCornerShape(13.dp)
            ) {
                if (publishing) {
                    CircularProgressIndicator(Modifier.size(19.dp), color = Color.White, strokeWidth = 2.dp)
                    Spacer(Modifier.width(9.dp))
                    Text("Обновляем…")
                } else {
                    Icon(Icons.Default.SystemUpdateAlt, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Опубликовать обновление")
                }
            }
        }
        if (message.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(message, color = if (messageIsError) Color(0xFFFF829A) else Color(0xFF76D99A), fontSize = 13.sp, lineHeight = 18.sp)
        }
        Spacer(Modifier.height(28.dp))
    }
}

private fun deleteGetoraListing(
    user: FirebaseUser,
    listingType: String,
    packageName: String,
    onResult: (Boolean, String) -> Unit
) {
    val handler = Handler(Looper.getMainLooper())
    user.getIdToken(false).addOnSuccessListener { tokenResult ->
        val token = tokenResult.token
        if (token.isNullOrBlank()) {
            onResult(false, "Не удалось получить токен авторизации.")
            return@addOnSuccessListener
        }
        Thread {
            var connection: HttpURLConnection? = null
            try {
                val url = URL("https://getora-play-api.onrender.com/listings/$listingType/$packageName")
                connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "DELETE"
                    connectTimeout = 30000
                    readTimeout = 120000
                    setRequestProperty("Authorization", "Bearer $token")
                }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                handler.post {
                    if (code in 200..299) onResult(true, "Публикация успешно удалена.")
                    else onResult(false, "Сервер отклонил удаление ($code): $body")
                }
            } catch (e: Exception) {
                handler.post { onResult(false, "Ошибка удаления: ${e.localizedMessage ?: "неизвестная ошибка"}") }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }.addOnFailureListener { e ->
        onResult(false, "Ошибка авторизации: ${e.localizedMessage ?: "неизвестная ошибка"}")
    }
}

private const val GETORA_PUBLISH_URL = "https://getora-play-api.onrender.com/publish"

private fun publishAppToServer(
    context: Context,
    user: FirebaseUser,
    apkUri: Uri,
    iconUri: Uri?,
    packageName: String,
    appName: String,
    description: String,
    versionName: String,
    versionCode: Int,
    releaseNotes: String,
    listingType: String,
    previousPackageName: String? = null,
    iconUrl: String = "",
    onResult: (Boolean, String) -> Unit
) {
    val mainHandler = Handler(Looper.getMainLooper())

    user.getIdToken(false)
        .addOnSuccessListener { tokenResult ->
            Thread {
                var connection: HttpURLConnection? = null
                try {
                    val boundary = "GETORA-${UUID.randomUUID()}"
                    val idToken = tokenResult.token
                    if (idToken.isNullOrBlank()) {
                        mainHandler.post {
                            onResult(false, "Не удалось получить токен авторизации.")
                        }
                        return@Thread
                    }

                    // Проверяем реальные данные APK до публикации.
                    // Это не позволяет записать в каталог versionCode,
                    // который отличается от версии внутри загружаемого файла.
                    val validationFile = java.io.File.createTempFile(
                        "getora-apk-check-",
                        ".apk",
                        context.cacheDir
                    )
                    try {
                        context.contentResolver.openInputStream(apkUri)?.use { input ->
                            validationFile.outputStream().use { output ->
                                input.copyTo(output)
                            }
                        } ?: throw IllegalStateException("Не удалось прочитать выбранный APK.")

                        val apkInfo = context.packageManager.getPackageArchiveInfo(
                            validationFile.absolutePath,
                            0
                        ) ?: throw IllegalArgumentException("Выбранный файл не является корректным APK.")

                        val apkVersionCode = if (android.os.Build.VERSION.SDK_INT >= 28) {
                            apkInfo.longVersionCode
                        } else {
                            @Suppress("DEPRECATION")
                            apkInfo.versionCode.toLong()
                        }

                        if (apkInfo.packageName != packageName) {
                            throw IllegalArgumentException(
                                "Package Name внутри APK (${apkInfo.packageName}) не совпадает с указанным ($packageName)."
                            )
                        }

                        if (apkVersionCode != versionCode.toLong()) {
                            throw IllegalArgumentException(
                                "Номер версии внутри APK ($apkVersionCode) не совпадает с указанным versionCode ($versionCode). Укажи правильный номер версии и опубликуй APK заново."
                            )
                        }
                    } finally {
                        validationFile.delete()
                    }

                    val httpConnection = (URL(GETORA_PUBLISH_URL).openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        doOutput = true
                        connectTimeout = 30_000
                        readTimeout = 300_000
                        setRequestProperty("Authorization", "Bearer ${idToken}")
                        setRequestProperty("Content-Type", "multipart/form-data; boundary=${boundary}")
                        setChunkedStreamingMode(64 * 1024)
                    }
                    connection = httpConnection

                    fun displayName(uri: Uri, fallback: String): String {
                        return context.contentResolver.query(
                            uri,
                            arrayOf(OpenableColumns.DISPLAY_NAME),
                            null,
                            null,
                            null
                        )?.use { cursor ->
                            if (cursor.moveToFirst()) cursor.getString(0) else null
                        }?.takeIf { it.isNotBlank() } ?: fallback
                    }

                    fun writeField(output: DataOutputStream, name: String, value: String) {
                        output.writeBytes("--${boundary}\r\n")
                        output.writeBytes("Content-Disposition: form-data; name=\"${name}\"\r\n\r\n")
                        output.write(value.toByteArray(Charsets.UTF_8))
                        output.writeBytes("\r\n")
                    }

                    fun writeFile(
                        output: DataOutputStream,
                        fieldName: String,
                        uri: Uri,
                        fallbackName: String,
                        contentType: String
                    ) {
                        val originalName = displayName(uri, fallbackName)
                            .replace("\"", "_")
                            .replace("\r", "")
                            .replace("\n", "")
                        val fileName = when {
                            fieldName == "apk" && !originalName.endsWith(".apk", true) ->
                                "${originalName}.apk"
                            fieldName == "icon" -> fallbackName
                            else -> originalName
                        }

                        output.writeBytes("--${boundary}\r\n")
                        output.writeBytes(
                            "Content-Disposition: form-data; name=\"${fieldName}\"; filename=\"${fileName}\"\r\n"
                        )
                        output.writeBytes("Content-Type: ${contentType}\r\n\r\n")

                        context.contentResolver.openInputStream(uri)?.use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                            }
                        } ?: throw IllegalStateException("Не удалось открыть выбранный файл.")

                        output.writeBytes("\r\n")
                    }

                    DataOutputStream(httpConnection.outputStream).use { output ->
                        writeField(output, "packageName", packageName)
                        writeField(output, "name", appName)
                        writeField(output, "description", description)
                        writeField(output, "iconUrl", iconUrl)
                        if (!previousPackageName.isNullOrBlank()) {
                            writeField(output, "previousPackageName", previousPackageName)
                        }
                        writeField(output, "latestVersionName", versionName)
                        writeField(output, "latestVersionCode", versionCode.toString())
                        writeField(output, "releaseNotes", releaseNotes)
                        writeField(output, "listingType", listingType)

                        writeFile(
                            output,
                            "apk",
                            apkUri,
                            "application.apk",
                            "application/vnd.android.package-archive"
                        )

                        if (iconUri != null) {
                            val iconType = context.contentResolver.getType(iconUri) ?: "image/png"
                            val iconExtension = when (iconType.lowercase()) {
                                "image/jpeg" -> "jpg"
                                "image/webp" -> "webp"
                                else -> "png"
                            }
                            writeFile(output, "icon", iconUri, "app-icon.${iconExtension}", iconType)
                        }

                        output.writeBytes("--${boundary}--\r\n")
                        output.flush()
                    }

                    val statusCode = httpConnection.responseCode
                    val responseText = (if (statusCode in 200..299) {
                        httpConnection.inputStream
                    } else {
                        httpConnection.errorStream
                    })?.bufferedReader()?.use { it.readText() }.orEmpty()

                    if (statusCode in 200..299) {
                        mainHandler.post {
                            onResult(true, if (listingType == "game") "Игра успешно опубликована в GETORA PLAY." else "Приложение успешно опубликовано в GETORA PLAY.")
                        }
                    } else {
                        mainHandler.post {
                            onResult(false, "Сервер отклонил публикацию (${statusCode}): ${responseText.take(500)}")
                        }
                    }
                } catch (error: Exception) {
                    mainHandler.post {
                        onResult(false, "Не удалось опубликовать приложение: ${error.localizedMessage ?: "ошибка соединения"}")
                    }
                } finally {
                    connection?.disconnect()
                }
            }.start()
        }
        .addOnFailureListener { error ->
            onResult(false, "Не удалось подтвердить аккаунт: ${error.localizedMessage ?: "ошибка авторизации"}")
        }
}

@Composable
fun AddAppScreen(
    user: FirebaseUser,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var listingType by remember { mutableStateOf("app") }
    var appName by remember { mutableStateOf("") }
    var packageName by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var versionName by remember { mutableStateOf("1.0.0") }
    var versionCode by remember { mutableStateOf("1") }
    var releaseNotes by remember { mutableStateOf("") }
    var iconUri by remember { mutableStateOf<Uri?>(null) }
    var apkUri by remember { mutableStateOf<Uri?>(null) }
    var publishing by remember { mutableStateOf(false) }
    var published by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var messageIsError by remember { mutableStateOf(false) }

    val iconPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri -> iconUri = uri }

    val apkPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> apkUri = uri }

    val formReady = appName.isNotBlank() &&
        packageName.matches(Regex("[A-Za-z0-9_.-]+")) &&
        description.isNotBlank() &&
        versionName.isNotBlank() &&
        (versionCode.toIntOrNull() ?: 0) > 0 &&
        apkUri != null

    Column(
        Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        PageHeader("Добавить приложение", onBack)
        Spacer(Modifier.height(16.dp))

        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(SurfaceColor).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            listOf("Приложения" to "app", "Игры" to "game").forEach { (label, type) ->
                val selected = listingType == type
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(11.dp))
                        .background(if (selected) Purple else Color.Transparent)
                        .clickable(enabled = !publishing && !published) {
                            listingType = type
                            message = ""
                            messageIsError = false
                        }.padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        }
        Spacer(Modifier.height(20.dp))

        Text(
            if (listingType == "game") "Информация об игре" else "Информация о приложении",
            color = MainText,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(14.dp))

        OutlinedTextField(
            value = appName,
            onValueChange = { appName = it; message = "" },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(if (listingType == "game") "Название игры" else "Название приложения") },
            singleLine = true,
            shape = RoundedCornerShape(13.dp)
        )
        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = packageName,
            onValueChange = { packageName = it.trim(); message = "" },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Package Name") },
            placeholder = { Text("com.example.myapp") },
            singleLine = true,
            shape = RoundedCornerShape(13.dp)
        )
        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = description,
            onValueChange = { description = it; message = "" },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(if (listingType == "game") "Описание игры" else "Описание приложения") },
            minLines = 3,
            shape = RoundedCornerShape(13.dp)
        )
        Spacer(Modifier.height(18.dp))

        Text(
            "Версия",
            color = MainText,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = versionName,
            onValueChange = { versionName = it; message = "" },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Название версии") },
            placeholder = { Text("1.0.0") },
            singleLine = true,
            shape = RoundedCornerShape(13.dp)
        )
        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = versionCode,
            onValueChange = { value -> versionCode = value.filter { it.isDigit() }; message = "" },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Код версии (versionCode)") },
            singleLine = true,
            shape = RoundedCornerShape(13.dp)
        )
        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = releaseNotes,
            onValueChange = { releaseNotes = it; message = "" },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Что нового в этой версии") },
            minLines = 2,
            shape = RoundedCornerShape(13.dp)
        )
        Spacer(Modifier.height(20.dp))

        Text(
            "Файлы приложения",
            color = MainText,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(10.dp))

        OutlinedButton(
            onClick = { iconPicker.launch("image/*") },
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(13.dp),
            enabled = !publishing && !published
        ) {
            Icon(Icons.Default.Image, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (iconUri == null) "Выбрать иконку" else "Иконка выбрана")
        }
        Spacer(Modifier.height(7.dp))
        Text(
            iconUri?.lastPathSegment ?: "PNG, JPG или WebP (необязательно)",
            color = SecondaryText,
            fontSize = 12.sp
        )
        Spacer(Modifier.height(13.dp))

        OutlinedButton(
            onClick = {
                apkPicker.launch(
                    arrayOf("application/vnd.android.package-archive", "application/octet-stream")
                )
            },
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(13.dp),
            enabled = !publishing && !published
        ) {
            Icon(Icons.Default.Android, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (apkUri == null) "Выбрать APK-файл" else "APK выбран")
        }
        Spacer(Modifier.height(7.dp))
        Text(
            apkUri?.lastPathSegment ?: if (listingType == "game") "Выбери APK-файл игры для публикации" else "Выбери APK приложения для публикации",
            color = SecondaryText,
            fontSize = 12.sp
        )

        if (message.isNotBlank()) {
            Spacer(Modifier.height(16.dp))
            Text(
                message,
                color = if (messageIsError) Color(0xFFFF829A) else Color(0xFF8FE3B0),
                fontSize = 13.sp,
                lineHeight = 19.sp
            )
        }

        Spacer(Modifier.height(22.dp))
        if (!formReady && !published) {
            Text(
                "Заполни обязательные поля и выбери APK — кнопка публикации появится автоматически.",
                color = SecondaryText,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
            Spacer(Modifier.height(12.dp))
        }

        if (formReady || publishing || published) {
            Button(
                onClick = {
                val parsedVersionCode = versionCode.toIntOrNull()
                when {
                    appName.isBlank() -> message = "Введи название приложения."
                    !packageName.matches(Regex("[A-Za-z0-9_.-]+")) ->
                        message = "Проверь Package Name: используй латинские буквы, цифры, точку, _ или -."
                    description.isBlank() -> message = "Добавь описание приложения."
                    versionName.isBlank() -> message = "Укажи название версии."
                    parsedVersionCode == null || parsedVersionCode <= 0 ->
                        message = "Код версии должен быть целым числом больше нуля."
                    apkUri == null -> message = "Сначала выбери APK-файл."
                    else -> {
                        publishing = true
                        message = "Отправляем APK на сервер. Не закрывай экран..."
                        messageIsError = false
                        publishAppToServer(
                            context = context,
                            user = user,
                            apkUri = apkUri!!,
                            iconUri = iconUri,
                            packageName = packageName.trim(),
                            appName = appName.trim(),
                            description = description.trim(),
                            versionName = versionName.trim(),
                            versionCode = parsedVersionCode,
                            releaseNotes = releaseNotes.trim(),
                            listingType = listingType
                        ) { success, resultMessage ->
                            publishing = false
                            published = success
                            message = resultMessage
                            messageIsError = !success
                        }
                    }
                }
                if (!publishing && !published && message.isNotBlank()) {
                    messageIsError = true
                }
            },
            modifier = Modifier.fillMaxWidth().height(54.dp),
            enabled = !publishing && !published,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Purple)
        ) {
            if (publishing) {
                CircularProgressIndicator(
                    Modifier.size(21.dp),
                    color = Color.White,
                    strokeWidth = 2.dp
                )
                Spacer(Modifier.width(10.dp))
                Text("ПУБЛИКУЕМ...")
            } else {
                Icon(Icons.Default.Publish, contentDescription = null)
                Spacer(Modifier.width(9.dp))
                Text(if (listingType == "game") "ОПУБЛИКОВАТЬ ИГРУ" else "ОПУБЛИКОВАТЬ ПРИЛОЖЕНИЕ")
            }
            }
        }

        if (published) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onBack,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(13.dp)
            ) {
                Text("Вернуться в кабинет разработчика")
            }
        }

        Spacer(Modifier.height(30.dp))
    }
}

@Composable
fun ProfileInfoCard(
    title: String,
    value: String
) {
    Column(
        Modifier.fillMaxWidth()
            .padding(bottom = 12.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(SurfaceColor)
            .padding(16.dp)
    ) {
        Text(title, color = SecondaryText, fontSize = 11.sp)
        Spacer(Modifier.height(6.dp))
        Text(value, color = MainText, fontSize = 15.sp)
    }
}

// ----------------------------------------------------
// АВАТАР
// ----------------------------------------------------

@Composable
fun AvatarView(
    profile: UserProfile,
    size: Int
) {
    var bitmap by remember(profile.avatarUrl) {
        mutableStateOf<android.graphics.Bitmap?>(null)
    }

    LaunchedEffect(profile.avatarUrl) {
        bitmap = null

        if (profile.avatarUrl.isNotBlank()) {
            try {
                FirebaseStorage.getInstance()
                    .getReferenceFromUrl(profile.avatarUrl)
                    .getBytes(5L * 1024L * 1024L)
                    .addOnSuccessListener { bytes ->
                        bitmap = BitmapFactory.decodeByteArray(
                            bytes,
                            0,
                            bytes.size
                        )
                    }
            } catch (_: Exception) {
                bitmap = null
            }
        }
    }

    Box(
        Modifier.size(size.dp)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    listOf(Purple, Color(0xFF442078))
                )
            )
            .border(
                2.dp,
                BrightPurple.copy(alpha = 0.7f),
                CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        val image = bitmap

        if (image != null) {
            Image(
                image.asImageBitmap(),
                contentDescription = "Аватар",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Text(
                profile.name.trim().firstOrNull()?.uppercase() ?: "?",
                color = Color.White,
                fontSize = (size * 0.43f).sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

// ----------------------------------------------------
// СОЗДАНИЕ И РЕДАКТИРОВАНИЕ ПРОФИЛЯ
// ----------------------------------------------------

@Composable
fun ProfileEditorScreen(
    user: FirebaseUser,
    initialProfile: UserProfile?,
    isFirstSetup: Boolean,
    onBack: (() -> Unit)?,
    onSaved: () -> Unit
) {
    var name by remember {
        mutableStateOf(initialProfile?.name.orEmpty())
    }
    var surname by remember {
        mutableStateOf(initialProfile?.surname.orEmpty())
    }
    var about by remember {
        mutableStateOf(initialProfile?.about.orEmpty())
    }
    var avatarUrl by remember {
        mutableStateOf(initialProfile?.avatarUrl.orEmpty())
    }
    var selectedImage by remember {
        mutableStateOf<Uri?>(null)
    }
    var loading by remember {
        mutableStateOf(false)
    }
    var error by remember {
        mutableStateOf("")
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        selectedImage = uri
    }

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                listOf(
                    Color(0xFF17102B),
                    Background,
                    Color(0xFF100B20)
                )
            )
        )
    ) {
        Box(
            Modifier.size(360.dp)
                .align(Alignment.TopCenter)
                .offset(y = (-210).dp)
                .background(
                    Brush.radialGradient(
                        listOf(
                            Color(0xAA9B5CFF),
                            Color(0x337B36FF),
                            Color.Transparent
                        )
                    ),
                    CircleShape
                )
        )

        Column(
            Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 23.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(24.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "GETORA",
                    color = Color.White,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.5.sp
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "PLAY",
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Black,
                    style = TextStyle(brush = NeonBrush)
                )
            }

            Spacer(Modifier.height(8.dp))
            Text(
                "ТВОЯ ПЛАТФОРМА ПРИЛОЖЕНИЙ",
                color = Color(0xFFAAA0C2),
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp
            )

            if (!isFirstSetup && onBack != null) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.Default.ArrowBack,
                            contentDescription = "Назад",
                            tint = MainText
                        )
                    }
                    Text(
                        "Изменить профиль",
                        color = MainText,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(Modifier.height(25.dp))

            Card(
                Modifier.fillMaxWidth().border(
                    1.dp,
                    Brush.linearGradient(
                        listOf(
                            BrightPurple,
                            Color(0x553F2868),
                            Purple
                        )
                    ),
                    RoundedCornerShape(28.dp)
                ),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(
                    containerColor = Color(0xF2191625)
                ),
                elevation = CardDefaults.cardElevation(18.dp)
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(23.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        if (isFirstSetup) "СОЗДАНИЕ АККАУНТА"
                        else "НАСТРОЙКИ АККАУНТА",
                        color = BrightPurple,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.8.sp
                    )

                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (isFirstSetup) "Создай свой профиль"
                        else "Твой профиль",
                        color = Color.White,
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(7.dp))
                    Text(
                        "Расскажи немного о себе.",
                        color = SecondaryText,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(25.dp))

                    Box(
                        Modifier.size(120.dp)
                            .shadow(15.dp, CircleShape)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(Purple, Color(0xFF442078))
                                )
                            )
                            .border(2.dp, BrightPurple, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            selectedImage != null -> {
                                Image(
                                    painter = rememberAsyncImagePainter(selectedImage),
                                    contentDescription = "Выбранная фотография",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            }

                            avatarUrl.isNotBlank() -> {
                                AvatarView(
                                    UserProfile(
                                        name = name,
                                        avatarUrl = avatarUrl
                                    ),
                                    120
                                )
                            }

                            else -> {
                                Text(
                                    name.trim().firstOrNull()?.uppercase() ?: "?",
                                    color = Color.White,
                                    fontSize = 48.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(15.dp))

                    OutlinedButton(
                        onClick = { picker.launch("image/*") },
                        shape = RoundedCornerShape(13.dp),
                        border = BorderStroke(
                            1.dp,
                            BrightPurple.copy(alpha = 0.7f)
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = BrightPurple
                        )
                    ) {
                        Icon(
                            Icons.Default.PhotoLibrary,
                            contentDescription = null
                        )
                        Spacer(Modifier.width(7.dp))
                        Text("Выбрать фотографию")
                    }

                    Spacer(Modifier.height(25.dp))
                    AuthPremiumLabel("ИМЯ *")
                    Spacer(Modifier.height(8.dp))

                    ProfileTextField(
                        value = name,
                        onValueChange = {
                            name = it
                            error = ""
                        },
                        placeholder = "Твоё имя"
                    )

                    Spacer(Modifier.height(17.dp))
                    AuthPremiumLabel("ФАМИЛИЯ")
                    Spacer(Modifier.height(8.dp))

                    ProfileTextField(
                        value = surname,
                        onValueChange = { surname = it },
                        placeholder = "Твоя фамилия"
                    )

                    Spacer(Modifier.height(17.dp))
                    AuthPremiumLabel("О СЕБЕ")
                    Spacer(Modifier.height(8.dp))

                    OutlinedTextField(
                        value = about,
                        onValueChange = {
                            if (it.length <= 500) about = it
                        },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = {
                            Text("Расскажи о себе", color = Color(0xFF777184))
                        },
                        minLines = 3,
                        maxLines = 5,
                        shape = RoundedCornerShape(16.dp),
                        colors = authFieldColors()
                    )

                    Text(
                        "${about.length}/500",
                        Modifier.fillMaxWidth().padding(top = 5.dp),
                        color = SecondaryText,
                        fontSize = 10.sp,
                        textAlign = TextAlign.End
                    )

                    if (error.isNotBlank()) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            error,
                            color = Color(0xFFFF829A),
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }

                    Spacer(Modifier.height(23.dp))

                    Box(
                        Modifier.fillMaxWidth()
                            .height(57.dp)
                            .shadow(17.dp, RoundedCornerShape(17.dp))
                            .clip(RoundedCornerShape(17.dp))
                            .background(NeonBrush)
                            .clickable(enabled = !loading) {
                                if (name.trim().isEmpty()) {
                                    error = "Пожалуйста, введи имя."
                                    return@clickable
                                }

                                loading = true
                                error = ""

                                fun saveProfile(finalAvatarUrl: String) {
                                    val data = hashMapOf(
                                        "name" to name.trim(),
                                        "surname" to surname.trim(),
                                        "about" to about.trim(),
                                        "email" to (user.email ?: ""),
                                        "avatarUrl" to finalAvatarUrl,
                                        "updatedAt" to System.currentTimeMillis()
                                    )

                                    FirebaseFirestore.getInstance()
                                        .collection("getoraPlayProfiles")
                                        .document(user.uid)
                                        .set(data, SetOptions.merge())
                                        .addOnSuccessListener {
                                            loading = false
                                            onSaved()
                                        }
                                        .addOnFailureListener {
                                            loading = false
                                            error =
                                                "Не удалось сохранить профиль: " +
                                                        (it.localizedMessage
                                                            ?: "неизвестная ошибка")
                                        }
                                }

                                val imageUri = selectedImage

                                if (imageUri != null) {
                                    val reference =
                                        FirebaseStorage.getInstance()
                                            .reference
                                            .child(
                                                "getoraPlayAvatars/${user.uid}/avatar.jpg"
                                            )

                                    reference.putFile(imageUri)
                                        .continueWithTask { task ->
                                            if (!task.isSuccessful) {
                                                throw task.exception
                                                    ?: Exception(
                                                        "Ошибка загрузки фотографии"
                                                    )
                                            }
                                            reference.downloadUrl
                                        }
                                        .addOnSuccessListener { uri ->
                                            avatarUrl = uri.toString()
                                            saveProfile(uri.toString())
                                        }
                                        .addOnFailureListener {
                                            loading = false
                                            error =
                                                "Не удалось загрузить фотографию: " +
                                                        (it.localizedMessage
                                                            ?: "неизвестная ошибка")
                                        }
                                } else {
                                    saveProfile(avatarUrl)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (loading) {
                            CircularProgressIndicator(
                                Modifier.size(23.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(
                                if (isFirstSetup) "СОЗДАТЬ ПРОФИЛЬ"
                                else "СОХРАНИТЬ ИЗМЕНЕНИЯ",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.sp
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(23.dp))
            Text(
                "SECURE ACCOUNT • GETORA PLAY",
                color = Color(0xFF716982),
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp
            )
            Spacer(Modifier.height(25.dp))
        }
    }
}

@Composable
fun ProfileTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        placeholder = {
            Text(placeholder, color = Color(0xFF777184))
        },
        shape = RoundedCornerShape(16.dp),
        colors = authFieldColors()
    )
}

// ----------------------------------------------------
// ----------------------------------------------------
// СТРАНИЦА ПРИЛОЖЕНИЯ И ВСТРОЕННАЯ ЗАГРУЗКА APK
// ----------------------------------------------------

@Composable
fun AppDetailsScreen(
    app: StoreApp,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val downloadPrefs = remember(app.packageName) {
        context.getSharedPreferences("getora_downloads", Context.MODE_PRIVATE)
    }
    val savedDownloadKey = "download_id_${app.packageName}"
    var downloadId by remember(app.packageName) {
        mutableStateOf(
            downloadPrefs.getLong(savedDownloadKey, -1L).takeIf { it >= 0L }
        )
    }
    var downloadProgress by remember(app.packageName) { mutableIntStateOf(0) }
    var downloadMessage by remember(app.packageName) { mutableStateOf("") }
    var pendingInstallUri by remember(app.packageName) { mutableStateOf<Uri?>(null) }
    var installedVersionCode by remember(app.packageName) { mutableStateOf<Long?>(null) }
    var showUninstallDialog by remember(app.packageName) { mutableStateOf(false) }

    fun refreshInstalledState() {
        val detectedVersionCode = try {
            val info = context.packageManager.getPackageInfo(app.packageName, 0)
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            null
        } catch (_: Exception) {
            null
        }

        installedVersionCode = detectedVersionCode

        // После подтверждения установки Android приложение появляется в PackageManager.
        // Сбрасываем URI загруженного APK, чтобы кнопка переключилась на «Открыть».
        if (
            detectedVersionCode != null &&
            (app.latestVersionCode <= 0L || detectedVersionCode >= app.latestVersionCode)
        ) {
            pendingInstallUri = null
            downloadPrefs.edit().remove(savedDownloadKey).apply()
            downloadMessage = ""
        }
    }

    // Проверяем состояние установленного приложения, в том числе после возврата
    // из системного установщика или после следующего открытия GETORA PLAY.
    LaunchedEffect(app.packageName) {
        while (true) {
            refreshInstalledState()
            delay(1000)
        }
    }

    fun openInstalledApp() {
        try {
            val launchIntent = context.packageManager
                .getLaunchIntentForPackage(app.packageName)
            if (launchIntent != null) {
                context.startActivity(launchIntent)
            } else {
                downloadMessage = "Не удалось найти экран запуска установленного приложения."
            }
        } catch (error: Exception) {
            downloadMessage = "Не удалось открыть приложение: ${error.localizedMessage ?: "ошибка"}"
        }
    }

    fun uninstallInstalledApp() {
        val packageUri = Uri.parse("package:${app.packageName}")

        try {
            // Не проверяем resolveActivity: ограничения видимости пакетов
            // могут ошибочно сообщить, что системный установщик недоступен.
            context.startActivity(
                Intent(Intent.ACTION_DELETE).apply {
                    data = packageUri
                }
            )
            downloadMessage = "Подтверди удаление в системном окне Android."
        } catch (firstError: Exception) {
            try {
                context.startActivity(
                    Intent(Intent.ACTION_UNINSTALL_PACKAGE).apply {
                        data = packageUri
                    }
                )
                downloadMessage = "Подтверди удаление в системном окне Android."
            } catch (secondError: Exception) {
                downloadMessage =
                    "Не удалось открыть удаление: ${secondError.localizedMessage ?: secondError.javaClass.simpleName}"
            }
        }
    }

    fun installDownloadedApk(uri: Uri) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            downloadMessage =
                "Разреши GETORA PLAY устанавливать приложения в настройках Android, " +
                "затем вернись и нажми кнопку установки ещё раз."
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                )
            )
            return
        }

        try {
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            downloadMessage = "Подтверди установку или обновление в окне Android."
        } catch (error: Exception) {
            downloadMessage = "Не удалось открыть установщик: ${error.localizedMessage ?: "ошибка"}"
        }
    }

    fun startApkDownload() {
        val downloadUri = try {
            Uri.parse(app.apkUrl.trim())
        } catch (_: Exception) {
            null
        }

        if (downloadUri == null ||
            downloadUri.host.isNullOrBlank() ||
            downloadUri.scheme !in listOf("https", "http")
        ) {
            downloadMessage = "Ссылка на APK отсутствует или некорректна. Попроси проверить публикацию приложения."
            return
        }

        try {
            val request = DownloadManager.Request(downloadUri)
                .setTitle(app.name)
                .setDescription("Загрузка приложения из GETORA PLAY")
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                )
                .setAllowedNetworkTypes(
                    DownloadManager.Request.NETWORK_WIFI or
                        DownloadManager.Request.NETWORK_MOBILE
                )
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)
                .addRequestHeader("User-Agent", "GETORA-PLAY Android")
                .addRequestHeader(
                    "Accept",
                    "application/vnd.android.package-archive, application/octet-stream, */*"
                )
                .setDestinationInExternalFilesDir(
                    context,
                    Environment.DIRECTORY_DOWNLOADS,
                    "${app.packageName.replace(Regex("[^A-Za-z0-9._-]"), "_")}.apk"
                )

            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            downloadProgress = 0
            downloadMessage = "Подключаемся к серверу загрузки…"
            val newDownloadId = manager.enqueue(request)
            downloadPrefs.edit().putLong(savedDownloadKey, newDownloadId).apply()
            downloadId = newDownloadId
        } catch (error: Exception) {
            downloadMessage = "Не удалось начать загрузку: ${error.localizedMessage ?: "проверь ссылку на APK"}"
        }
    }

    LaunchedEffect(downloadId) {
        val currentId = downloadId ?: return@LaunchedEffect
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

        while (true) {
            val cursor = manager.query(DownloadManager.Query().setFilterById(currentId))
            if (cursor == null || !cursor.moveToFirst()) {
                cursor?.close()
                downloadMessage = "Не удалось проверить состояние загрузки."
                downloadPrefs.edit().remove(savedDownloadKey).apply()
                downloadId = null
                break
            }

            val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val downloaded = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            val reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            cursor.close()

            if (total > 0L) {
                downloadProgress = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
            }

            when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    pendingInstallUri = manager.getUriForDownloadedFile(currentId)
                    downloadPrefs.edit().remove(savedDownloadKey).apply()
                    downloadId = null
                    downloadProgress = 100
                    downloadMessage = if (pendingInstallUri != null) {
                        "Загрузка завершена. Нажми кнопку установки."
                    } else {
                        "Файл загружен, но Android не вернул адрес файла."
                    }
                    break
                }
                DownloadManager.STATUS_FAILED -> {
                    downloadMessage = "Не удалось скачать APK. Код ошибки: $reason"
                    downloadPrefs.edit().remove(savedDownloadKey).apply()
                    downloadId = null
                    break
                }
                DownloadManager.STATUS_PENDING -> {
                    downloadMessage = "Ожидаем подключения к серверу загрузки…"
                }
                DownloadManager.STATUS_PAUSED -> {
                    downloadMessage = when (reason) {
                        DownloadManager.PAUSED_WAITING_FOR_NETWORK ->
                            "Ожидаем подключение к интернету…"
                        DownloadManager.PAUSED_WAITING_TO_RETRY ->
                            "Сервер временно не отвечает. Android повторит попытку…"
                        DownloadManager.PAUSED_QUEUED_FOR_WIFI ->
                            "Загрузка ожидает подключения к Wi-Fi…"
                        else ->
                            "Загрузка приостановлена. Код состояния: $reason"
                    }
                }
                else -> downloadMessage = "Загрузка приложения…"
            }
            delay(400)
        }
    }

    val isInstalled = installedVersionCode != null
    val needsUpdate = isInstalled &&
        app.latestVersionCode > 0L &&
        installedVersionCode!! < app.latestVersionCode

    if (showUninstallDialog) {
        AlertDialog(
            onDismissRequest = { showUninstallDialog = false },
            title = {
                Text(
                    "Удалить приложение?",
                    color = MainText,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    "Вы действительно хотите удалить приложение «${app.name}» с устройства?",
                    color = SecondaryText
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showUninstallDialog = false
                        uninstallInstalledApp()
                    }
                ) {
                    Text("Подтвердить", color = Color(0xFFFF7185))
                }
            },
            dismissButton = {
                TextButton(onClick = { showUninstallDialog = false }) {
                    Text("Отмена", color = BrightPurple)
                }
            },
            containerColor = SurfaceColor,
            titleContentColor = MainText,
            textContentColor = SecondaryText
        )
    }


    Column(
        Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Row(
            Modifier.padding(top = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Назад", tint = MainText)
            }
            Spacer(Modifier.width(8.dp))
            Text(app.name, color = MainText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }

        Spacer(Modifier.height(28.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            StoreAppIcon(app, 82)
            Spacer(Modifier.width(18.dp))
            Column {
                Text(app.name, color = MainText, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    if (app.latestVersionName.isNotBlank()) "Версия ${app.latestVersionName}" else app.packageName,
                    color = SecondaryText,
                    fontSize = 13.sp
                )
                if (isInstalled) {
                    Text("Установлено", color = Color(0xFF76D99A), fontSize = 11.sp)
                }
            }
        }

        Spacer(Modifier.height(25.dp))
        if (isInstalled) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { showUninstallDialog = true },
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFFFF7185)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF7185))
                ) {
                    Text("Удалить")
                }

                Button(
                    onClick = {
                        when {
                            pendingInstallUri != null -> installDownloadedApk(pendingInstallUri!!)
                            downloadId != null -> Unit
                            needsUpdate -> startApkDownload()
                            else -> openInstalledApp()
                        }
                    },
                    modifier = Modifier.weight(1f).height(48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Purple),
                    shape = RoundedCornerShape(12.dp),
                    enabled = downloadId == null || pendingInstallUri != null
                ) {
                    Text(
                        when {
                            pendingInstallUri != null -> "Установить"
                            downloadId != null -> "Загрузка…"
                            needsUpdate -> "Обновить"
                            else -> "Открыть"
                        },
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        } else {
            Button(
                onClick = {
                    if (pendingInstallUri != null) installDownloadedApk(pendingInstallUri!!)
                    else if (downloadId == null) startApkDownload()
                },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Purple),
                shape = RoundedCornerShape(12.dp),
                enabled = downloadId == null || pendingInstallUri != null
            ) {
                Text(
                    when {
                        pendingInstallUri != null -> "Установить"
                        downloadId != null -> "Загрузка…"
                        else -> "Скачать"
                    },
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (downloadId != null || pendingInstallUri != null) {
            Spacer(Modifier.height(14.dp))
            LinearProgressIndicator(
                progress = { downloadProgress / 100f },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(10.dp)),
                color = BrightPurple,
                trackColor = SurfaceColor
            )
            Spacer(Modifier.height(7.dp))
            Text("$downloadProgress%", color = BrightPurple, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }

        if (downloadMessage.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(downloadMessage, color = SecondaryText, fontSize = 12.sp, lineHeight = 18.sp)
        }

        Spacer(Modifier.height(30.dp))
        Text("Описание", color = MainText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Text(app.description.ifBlank { "Описание пока не добавлено." }, color = SecondaryText, fontSize = 14.sp)

        if (app.releaseNotes.isNotBlank()) {
            Spacer(Modifier.height(24.dp))
            Text("Что нового", color = MainText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text(app.releaseNotes, color = SecondaryText, fontSize = 14.sp)
        }

        Spacer(Modifier.height(24.dp))
        Text("Идентификатор приложения", color = MainText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(app.packageName, color = SecondaryText, fontSize = 13.sp)
    }
}

// ----------------------------------------------------
// ПУСТОЕ СОСТОЯНИЕ
// ----------------------------------------------------

@Composable
fun EmptyState(message: String) {
    Box(
        Modifier.fillMaxWidth().padding(top = 90.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            message,
            color = SecondaryText,
            fontSize = 14.sp
        )
    }
}
