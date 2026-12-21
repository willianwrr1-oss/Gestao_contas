package com.willian.nuvem

import androidx.core.content.FileProvider

/**
 * Provedor só para entregar ao instalador do Android o APK baixado em cache/update/.
 * Fica separado do provedor de arquivos do app, de propósito (authority própria).
 */
class UpdateFileProvider : FileProvider()
