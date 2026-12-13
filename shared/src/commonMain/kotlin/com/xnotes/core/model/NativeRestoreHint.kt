package com.xnotes.core.model

import com.xnotes.core.util.DocumentKind

data class NativeRestoreHint(val documentId:String,val path:String?,val kind:DocumentKind)
