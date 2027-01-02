// Copyright © 2026 Zephyr. Todos los derechos reservados.
package com.example.model

import android.content.Context
import com.example.R

data class ThirdPartyNotice(
    val id: String,
    val name: String,
    val version: String,
    val category: String,
    val licenseName: String,
    val copyrightOwner: String,
    val licenseText: String
)

/**
 * Proveedor offline de la licencia GNU GPL v3.0 de Demuvys y del catálogo manual
 * completo de avisos legales de bibliotecas y tipografías de terceros.
 */
object LicenseCatalog {

    const val CREDITS_MAKER = "Maked by: Zephyr"
    const val COPYRIGHT_LINE = "© 2026 Zephyr • Licencia GNU GPL v3.0"

    private const val APACHE_2_FULL_TEXT = """Apache License
Version 2.0, January 2004
http://www.apache.org/licenses/

TERMS AND CONDITIONS FOR USE, REPRODUCTION, AND DISTRIBUTION

1. Definitions.
"License" shall mean the terms and conditions for use, reproduction, and distribution as defined by Sections 1 through 9 of this document.
"Licensor" shall mean the copyright owner or entity authorized by the copyright owner that is granting the License.
"Legal Entity" shall mean the union of the acting entity and all other entities that control, are controlled by, or are under common control with that entity.
"You" (or "Your") shall mean an individual or Legal Entity exercising permissions granted by this License.
"Source" form shall mean the preferred form for making modifications, including but not limited to software source code, documentation source, and configuration files.
"Object" form shall mean any form resulting from mechanical transformation or translation of a Source form, including but not limited to compiled object code, generated documentation, and conversions to other media types.
"Work" shall mean the work of authorship, whether in Source or Object form, made available under the License.
"Derivative Works" shall mean any work, whether in Source or Object form, that is based on (or derived from) the Work.
"Contribution" shall mean any work of authorship submitted to the Licensor for inclusion in the Work.
"Contributor" shall mean Licensor and any individual or Legal Entity on behalf of whom a Contribution has been received by Licensor.

2. Grant of Copyright License. Subject to the terms and conditions of this License, each Contributor hereby grants to You a perpetual, worldwide, non-exclusive, no-charge, royalty-free, irrevocable copyright license to reproduce, prepare Derivative Works of, publicly display, publicly perform, sublicense, and distribute the Work and such Derivative Works in Source or Object form.

3. Grant of Patent License. Subject to the terms and conditions of this License, each Contributor hereby grants to You a perpetual, worldwide, non-exclusive, no-charge, royalty-free, irrevocable patent license to make, have made, use, offer to sell, sell, import, and otherwise transfer the Work.

4. Redistribution. You may reproduce and distribute copies of the Work or Derivative Works thereof in any medium, with or without modifications, and in Source or Object form, provided that You meet the following conditions:
(a) You must give any other recipients of the Work or Derivative Works a copy of this License; and
(b) You must cause any modified files to carry prominent notices stating that You changed the files; and
(c) You must retain, in the Source form of any Derivative Works that You distribute, all copyright, patent, trademark, and attribution notices from the Source form of the Work; and
(d) If the Work includes a "NOTICE" text file as part of its distribution, then any Derivative Works that You distribute must include a readable copy of the attribution notices contained within such NOTICE file.

5. Submission of Contributions. Unless You explicitly state otherwise, any Contribution intentionally submitted for inclusion in the Work by You to the Licensor shall be under the terms and conditions of this License, without any additional terms or conditions.

6. Trademarks. This License does not grant permission to use the trade names, trademarks, service marks, or product names of the Licensor.

7. Disclaimer of Warranty. Unless required by applicable law or agreed to agreed to in writing, Licensor provides the Work on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.

8. Limitation of Liability. In no event and under no legal theory shall any Contributor be liable to You for damages, including any direct, indirect, special, incidental, or consequential damages arising out of this License or out of the use or inability to use the Work.

9. Accepting Warranty or Additional Liability. While redistributing the Work or Derivative Works thereof, You may choose to offer, and charge a fee for, acceptance of support, warranty, indemnity, or other liability obligations consistent with this License."""

    private const val BSD_3_NANOHTTPD_TEXT = """BSD 3-Clause License
Copyright (c) 2012-2013, Paul S. Hawke, 2001,2005-2013 Jarno Elonen, 2010, Konstantinos Togias
All rights reserved.

Redistribution and use in source and binary forms, with or without modification, are permitted provided that the following conditions are met:

1. Redistributions of source code must retain the above copyright notice, this list of conditions and the following disclaimer.

2. Redistributions in binary form must reproduce the above copyright notice, this list of conditions and the following disclaimer in the documentation and/or other materials provided with the distribution.

3. Neither the name of the copyright holder nor the names of its contributors may be used to endorse or promote products derived from this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE."""

    private const val GOOGLE_SDK_TERMS_TEXT = """Android Software Development Kit & Google Play Services Terms Notice
Copyright © Google LLC. All rights reserved.

Use of Google Play Services Cast Framework is governed by the Android Software Development Kit License Agreement and the Google APIs Terms of Service. Redistribution inside compiled Android application binaries is permitted subject to compliance with Google Play Services runtime requirements and brand attribution guidelines.

THIS SDK IS PROVIDED BY GOOGLE LLC "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES ARE DISCLAIMED."""

    private const val SIL_OFL_1_1_TEXT = """SIL OPEN FONT LICENSE Version 1.1 - 26 February 2007

PREAMBLE
The goals of the Open Font License (OFL) are to stimulate worldwide development of collaborative font projects, to support the font creation efforts of academic and linguistic communities, and to provide a free and open framework in which fonts may be shared and improved in partnership with others.

DEFINITIONS
"Font Software" refers to the set of files released by the Copyright Holder(s) under this license and clearly marked as such.
"Original Version" refers to the collection of Font Software components as distributed by the Copyright Holder(s).
"Modified Version" refers to any derivative made by adding to, deleting, or substituting any of the components of the Original Version.

PERMISSION & CONDITIONS
Permission is hereby granted, free of charge, to any person obtaining a copy of the Font Software, to use, study, copy, merge, embed, modify, redistribute, and sell modified and unmodified copies of the Font Software, subject to the following conditions:

1) Neither the Font Software nor any of its individual components, in Original or Modified Versions, may be sold by itself.

2) Original or Modified Versions of the Font Software may be bundled, redistributed and/or sold with any software, provided that each copy contains the above copyright notice and this license. These can be included either as stand-alone text files, human-readable headers or in the appropriate machine-readable metadata fields within text or binary files as long as those fields can be easily viewed by the user.

3) No Modified Version of the Font Software may use the Reserved Font Name(s) unless explicit written permission is granted by the corresponding Copyright Holder.

4) The name(s) of the Copyright Holder(s) or the Author(s) of the Font Software shall not be used to promote, endorse or advertise any Modified Version, except to acknowledge the contribution(s) of the Copyright Holder(s) and the Author(s) or with their explicit written permission.

5) The Font Software, modified or unmodified, in part or in whole, must be distributed entirely under this license, and must not be distributed under any other license.

TERMINATION
This license becomes null and void if any of the above conditions are not met.

DISCLAIMER
THE FONT SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO ANY WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT OF COPYRIGHT, PATENT, TRADEMARK, OR OTHER RIGHT."""

    private const val MIT_THINKING_ORBS_TEXT = """MIT License

Copyright (c) 2026 Jakub Antalik

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE."""

    fun loadProprietaryLicenseText(context: Context?): String {
        if (context == null) {
            return """
            GNU GENERAL PUBLIC LICENSE
            Version 3, 29 June 2007
            $CREDITS_MAKER
            $COPYRIGHT_LINE
            Software libre distribuido bajo la licencia GNU General Public License v3.0 (GPL-3.0).
            """.trimIndent()
        }
        return runCatching {
            context.resources.openRawResource(R.raw.demuvys_license)
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
                .trim()
        }.getOrElse {
            """
            GNU GENERAL PUBLIC LICENSE
            Version 3, 29 June 2007
            $CREDITS_MAKER
            $COPYRIGHT_LINE
            Software libre distribuido bajo la licencia GNU General Public License v3.0 (GPL-3.0).
            """.trimIndent()
        }
    }

    val libraryNotices: List<ThirdPartyNotice> = listOf(
        ThirdPartyNotice(
            id = "media3",
            name = "AndroidX Media3 (ExoPlayer, Session, UI, Cast)",
            version = "1.6.1",
            category = "Audio y Cast",
            licenseName = "Apache License 2.0",
            copyrightOwner = "AOSP / Google LLC",
            licenseText = APACHE_2_FULL_TEXT
        ),
        ThirdPartyNotice(
            id = "apple_alac",
            name = "Apple Lossless Audio Codec (ALAC) Reference Decoder (Port Kotlin)",
            version = "Reference (16/20/24/32-bit, hasta 384 kHz)",
            category = "Decodificador ALAC integrado",
            licenseName = "Apache License 2.0",
            copyrightOwner = "Copyright © 2011 Apple Inc. All rights reserved.",
            licenseText = APACHE_2_FULL_TEXT
        ),
        ThirdPartyNotice(
            id = "compose",
            name = "Jetpack Compose (BOM, UI, Graphics, Material 3)",
            version = "2024.09.00",
            category = "Interfaz UI",
            licenseName = "Apache License 2.0",
            copyrightOwner = "AOSP / Google LLC",
            licenseText = APACHE_2_FULL_TEXT
        ),
        ThirdPartyNotice(
            id = "activity_compose",
            name = "AndroidX Activity Compose",
            version = "1.10.1",
            category = "Interfaz UI",
            licenseName = "Apache License 2.0",
            copyrightOwner = "AOSP / Google LLC",
            licenseText = APACHE_2_FULL_TEXT
        ),
        ThirdPartyNotice(
            id = "navigation_compose",
            name = "AndroidX Navigation Compose",
            version = "2.8.9",
            category = "Navegación",
            licenseName = "Apache License 2.0",
            copyrightOwner = "AOSP / Google LLC",
            licenseText = APACHE_2_FULL_TEXT
        ),
        ThirdPartyNotice(
            id = "lifecycle",
            name = "AndroidX Lifecycle (Runtime, ViewModel, Compose)",
            version = "2.8.7",
            category = "Arquitectura",
            licenseName = "Apache License 2.0",
            copyrightOwner = "AOSP / Google LLC",
            licenseText = APACHE_2_FULL_TEXT
        ),
        ThirdPartyNotice(
            id = "room",
            name = "AndroidX Room (Runtime, KTX, Paging, KSP)",
            version = "2.7.0",
            category = "Base de datos local",
            licenseName = "Apache License 2.0",
            copyrightOwner = "AOSP / Google LLC",
            licenseText = APACHE_2_FULL_TEXT
        ),
        ThirdPartyNotice(
            id = "paging",
            name = "AndroidX Paging (Runtime KTX, Compose)",
            version = "3.3.6",
            category = "Paginación",
            licenseName = "Apache License 2.0",
            copyrightOwner = "AOSP / Google LLC",
            licenseText = APACHE_2_FULL_TEXT
        ),
        ThirdPartyNotice(
            id = "datastore",
            name = "AndroidX DataStore Preferences",
            version = "1.1.7",
            category = "Preferencias",
            licenseName = "Apache License 2.0",
            copyrightOwner = "AOSP / Google LLC",
            licenseText = APACHE_2_FULL_TEXT
        ),
        ThirdPartyNotice(
            id = "workmanager",
            name = "AndroidX WorkManager",
            version = "2.10.0",
            category = "Tareas en segundo plano",
            licenseName = "Apache License 2.0",
            copyrightOwner = "AOSP / Google LLC",
            licenseText = APACHE_2_FULL_TEXT
        ),
        ThirdPartyNotice(
            id = "core_ktx",
            name = "AndroidX Core KTX",
            version = "1.18.0",
            category = "Núcleo Android",
            licenseName = "Apache License 2.0",
            copyrightOwner = "AOSP / Google LLC",
            licenseText = APACHE_2_FULL_TEXT
        ),
        ThirdPartyNotice(
            id = "documentfile",
            name = "AndroidX DocumentFile",
            version = "1.1.0",
            category = "Almacenamiento SAF",
            licenseName = "Apache License 2.0",
            copyrightOwner = "AOSP / Google LLC",
            licenseText = APACHE_2_FULL_TEXT
        ),
        ThirdPartyNotice(
            id = "palette",
            name = "AndroidX Palette KTX",
            version = "1.0.0",
            category = "Extracción de color",
            licenseName = "Apache License 2.0",
            copyrightOwner = "AOSP / Google LLC",
            licenseText = APACHE_2_FULL_TEXT
        ),
        ThirdPartyNotice(
            id = "mediarouter",
            name = "AndroidX MediaRouter",
            version = "1.7.0",
            category = "Rutas de transmisión",
            licenseName = "Apache License 2.0",
            copyrightOwner = "AOSP / Google LLC",
            licenseText = APACHE_2_FULL_TEXT
        ),
        ThirdPartyNotice(
            id = "coroutines",
            name = "Kotlinx Coroutines (Core & Android)",
            version = "1.10.2",
            category = "Concurrencia",
            licenseName = "Apache License 2.0",
            copyrightOwner = "JetBrains s.r.o.",
            licenseText = APACHE_2_FULL_TEXT
        ),
        ThirdPartyNotice(
            id = "koin",
            name = "Koin (Android & AndroidX Compose)",
            version = "4.0.2",
            category = "Inyección de dependencias",
            licenseName = "Apache License 2.0",
            copyrightOwner = "Kotzilla / InsertKoinIO",
            licenseText = APACHE_2_FULL_TEXT
        ),
        ThirdPartyNotice(
            id = "coil",
            name = "Coil Compose",
            version = "2.7.0",
            category = "Carga de imágenes",
            licenseName = "Apache License 2.0",
            copyrightOwner = "Coil Contributors",
            licenseText = APACHE_2_FULL_TEXT
        ),
        ThirdPartyNotice(
            id = "nanohttpd",
            name = "NanoHTTPD",
            version = "2.3.1",
            category = "Servidor HTTP local Cast",
            licenseName = "BSD 3-Clause License",
            copyrightOwner = "Jarno Elonen, Paul S. Hawke, Konstantinos Togias",
            licenseText = BSD_3_NANOHTTPD_TEXT
        ),
        ThirdPartyNotice(
            id = "cast_framework",
            name = "Google Play Services Cast Framework",
            version = "22.0.0",
            category = "Google Cast",
            licenseName = "Android SDK / Google APIs Terms",
            copyrightOwner = "Google LLC",
            licenseText = GOOGLE_SDK_TERMS_TEXT
        ),
        ThirdPartyNotice(
            id = "haze_blur",
            name = "Haze (Port reducido para Android)",
            version = "2.2.0",
            category = "Desenfoque y vidrio (Glassmorphism)",
            licenseName = "Apache License 2.0",
            copyrightOwner = "Christopher Banes y colaboradores",
            licenseText = APACHE_2_FULL_TEXT
        ),
        ThirdPartyNotice(
            id = "thinking_orbs",
            name = "Thinking Orbs (Jakub Antalik, MIT)",
            version = "0.3.1",
            category = "Indicadores 3D (Compose)",
            licenseName = "MIT License",
            copyrightOwner = "Copyright (c) 2026 Jakub Antalik",
            licenseText = MIT_THINKING_ORBS_TEXT
        )
    )

    val fontNotices: List<ThirdPartyNotice> = BuiltInFontCatalog.entries
        .filter { it.origin == FontOrigin.BUILT_IN }
        .map { font ->
            val isApache = font.licenseName.contains("Apache", ignoreCase = true)
            ThirdPartyNotice(
                id = "font_${font.id}",
                name = "Tipografía ${font.displayName}",
                version = if (font.isVariable) "Variable TTF" else "Static TTF",
                category = "Fuente incluida",
                licenseName = font.licenseName,
                copyrightOwner = font.displayName,
                licenseText = if (isApache) APACHE_2_FULL_TEXT else SIL_OFL_1_1_TEXT
            )
        }

    val allThirdPartyNotices: List<ThirdPartyNotice> = libraryNotices + fontNotices
}
