package com.smnexstudio.panelglass.core.ocr.di

import com.smnexstudio.panelglass.core.ocr.Inpainter
import com.smnexstudio.panelglass.core.ocr.MlKitTextDetector
import com.smnexstudio.panelglass.core.ocr.NullInpainter
import com.smnexstudio.panelglass.core.ocr.TextDetector
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class OcrModule {
    @Binds abstract fun textDetector(impl: MlKitTextDetector): TextDetector
    @Binds abstract fun inpainter(impl: NullInpainter): Inpainter
}
