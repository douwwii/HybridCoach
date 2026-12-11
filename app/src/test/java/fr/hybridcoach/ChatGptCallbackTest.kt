package fr.hybridcoach

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import fr.hybridcoach.coach.ChatGptSignIn
import java.net.Socket
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ChatGptCallbackTest {
    @Test(timeout = 15_000)
    fun acceptsTheBrowserCallback() {
        checkBrowserCallback(openIdleConnection = false)
    }

    @Test(timeout = 15_000)
    fun acceptsTheBrowserCallbackAfterAnIdleConnection() {
        checkBrowserCallback(openIdleConnection = true)
    }

    @Test
    fun finishesTheCallbackWhenOpeningTheBrowserFails() = runBlocking {
        val signIn = ChatGptSignIn(ApplicationProvider.getApplicationContext<Context>())
        val finished = CompletableDeferred<Unit>()
        val launchFailure = IllegalStateException("Navigateur indisponible")

        val result = runCatching {
            signIn.signIn(onCallbackFinished = { finished.complete(Unit) }) { throw launchFailure }
        }

        val error = result.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals(launchFailure.message, error?.message)
        assertTrue(finished.isCompleted)
    }

    private fun checkBrowserCallback(openIdleConnection: Boolean) = runBlocking {
        val authorize = CompletableDeferred<Uri>()
        val finished = CompletableDeferred<Unit>()
        val signIn = ChatGptSignIn(ApplicationProvider.getApplicationContext<Context>())
        val login = async(Dispatchers.IO) {
            runCatching {
                signIn.signIn(onCallbackFinished = { finished.complete(Unit) }) { authorize.complete(it) }
            }
        }
        val url = authorize.await()
        val callback = Uri.parse(requireNotNull(url.getQueryParameter("redirect_uri")))
        val state = requireNotNull(url.getQueryParameter("state"))

        val idle = if (openIdleConnection) Socket("127.0.0.1", callback.port) else null
        val (status, body) = idle.use {
            Socket("127.0.0.1", callback.port).use { browser ->
                browser.soTimeout = 2_500
                val request = "GET ${callback.path}?error=access_denied&state=$state HTTP/1.1\r\n" +
                    "Host: 127.0.0.1:${callback.port}\r\nConnection: keep-alive\r\n\r\n"
                browser.getOutputStream().write(request.encodeToByteArray())
                browser.getInputStream().bufferedReader().use { reader ->
                    val statusLine = reader.readLine()
                    while (!reader.readLine().isNullOrEmpty()) Unit
                    statusLine to reader.readText()
                }
            }
        }

        assertEquals("HTTP/1.1 200 OK", status)
        assertFalse(body.isBlank())
        assertEquals("Connexion ChatGPT refusée ou annulée.", login.await().exceptionOrNull()?.message)
        assertTrue(finished.isCompleted)
    }
}
