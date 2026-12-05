package com.shiguang.baby.widget

class GrowthWidgetProvider : BaseGrowthWidgetProvider() {
    override val variant: WidgetVariant = WidgetVariant.FOUR_BY_TWO
}

class GrowthWidgetCompactProvider : BaseGrowthWidgetProvider() {
    override val variant: WidgetVariant = WidgetVariant.FOUR_BY_ONE
}

class GrowthWidgetSquareProvider : BaseGrowthWidgetProvider() {
    override val variant: WidgetVariant = WidgetVariant.TWO_BY_TWO
}

class GrowthWidgetPhotoProvider : BaseGrowthWidgetProvider() {
    override val variant: WidgetVariant = WidgetVariant.TWO_BY_TWO_PHOTO
}

class GrowthWidgetDayProvider : BaseGrowthWidgetProvider() {
    override val variant: WidgetVariant = WidgetVariant.FOUR_BY_TWO_DAY
}

class GrowthWidgetPolaroidProvider : BaseGrowthWidgetProvider() {
    override val variant: WidgetVariant = WidgetVariant.TWO_BY_TWO_POLAROID
}
