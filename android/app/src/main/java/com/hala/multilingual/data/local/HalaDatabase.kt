package com.hala.multilingual.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        CourseEntity::class,
        LessonEntity::class,
        DictEntity::class,
        FavoriteEntity::class,
        ProgressEntity::class,
        QuizResultEntity::class,
        AttemptEntity::class,
        ActivityEntity::class,
        ChatMessageEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class HalaDatabase : RoomDatabase() {
    abstract fun courses(): CourseDao
    abstract fun lessons(): LessonDao
    abstract fun dict(): DictDao
    abstract fun favorites(): FavoriteDao
    abstract fun progress(): ProgressDao
    abstract fun quiz(): QuizDao
    abstract fun attempts(): AttemptDao
    abstract fun activity(): ActivityDao
    abstract fun chat(): ChatDao
}
