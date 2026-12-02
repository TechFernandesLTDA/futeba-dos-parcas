package com.futebadosparcas.ui

import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.ui.unit.dp
import com.futebadosparcas.ui.components.modern.resolveAdaptiveNavigationSuiteType
import com.futebadosparcas.ui.theme.AppDimensions
import java.io.File
import java.nio.charset.StandardCharsets
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Testes de contrato automatizados dos requisitos UX/UI 2026-2027 (REQUISITOS_UX.md).
 * Executam na JVM sem Robolectric nem emulador/aparelho físico.
 */
class UxRequirements2026ContractTest {

    private fun resolveRepoFile(relativePath: String): File {
        val workingDir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        return generateSequence(workingDir) { it.parentFile }
            .map { File(it, relativePath) }
            .firstOrNull { it.exists() }
            ?: File(relativePath)
    }

    @Test
    fun `REQUISITOS_UX exists at repo root with required Futeba context and deliverables`() {
        val doc = resolveRepoFile("REQUISITOS_UX.md")
        assertTrue(doc.exists(), "REQUISITOS_UX.md deve existir na raiz do repositório")

        val content = doc.readText(StandardCharsets.UTF_8)
        assertTrue(content.contains("Futeba dos Parças"), "REQUISITOS_UX.md deve mencionar Futeba dos Parças")
        assertTrue(content.contains("## 0."), "REQUISITOS_UX.md deve conter a Seção 0")
        assertTrue(content.contains("## 14."), "REQUISITOS_UX.md deve conter a Seção 14")
        assertTrue(content.contains("## 15."), "REQUISITOS_UX.md deve conter a Seção 15")
    }

    @Test
    fun `AndroidManifest enables predictive back resizability verified app links and avoids portrait lock`() {
        val manifest = resolveRepoFile("app/src/main/AndroidManifest.xml")
        assertTrue(manifest.exists(), "app/src/main/AndroidManifest.xml deve existir")

        val xml = manifest.readText(StandardCharsets.UTF_8)
        assertTrue(
            xml.contains("""android:enableOnBackInvokedCallback="true""""),
            "Voltar preditivo deve estar habilitado no AndroidManifest.xml"
        )
        assertTrue(
            xml.contains("""android:resizeableActivity="true""""),
            "Redimensionamento deve estar habilitado no AndroidManifest.xml"
        )
        assertTrue(
            xml.contains("""android:autoVerify="true""""),
            "App Links verificados devem declarar android:autoVerify=\"true\""
        )
        assertFalse(
            xml.contains("""android:screenOrientation="portrait""""),
            "AndroidManifest.xml não deve travar orientação em portrait (Android 16+/17)"
        )
    }

    @Test
    fun `AppDimensions minimum interactive touch targets meet 48dp requirement`() {
        assertTrue(
            AppDimensions.height_button_large >= 48.dp,
            "AppDimensions.height_button_large deve ser >= 48.dp"
        )
        assertTrue(
            AppDimensions.height_tab_row >= 48.dp,
            "AppDimensions.height_tab_row deve ser >= 48.dp"
        )
        assertTrue(
            AppDimensions.spacing_small >= 8.dp,
            "AppDimensions.spacing_small entre alvos deve ser >= 8.dp"
        )
    }

    @Test
    fun `resolveAdaptiveNavigationSuiteType switches from NavigationBar to NavigationRail at 600dp`() {
        assertEquals(NavigationSuiteType.NavigationBar, resolveAdaptiveNavigationSuiteType(360))
        assertEquals(NavigationSuiteType.NavigationBar, resolveAdaptiveNavigationSuiteType(599))
        assertEquals(NavigationSuiteType.NavigationRail, resolveAdaptiveNavigationSuiteType(600))
        assertEquals(NavigationSuiteType.NavigationRail, resolveAdaptiveNavigationSuiteType(840))
        assertEquals(NavigationSuiteType.NavigationRail, resolveAdaptiveNavigationSuiteType(1200))
    }
}
