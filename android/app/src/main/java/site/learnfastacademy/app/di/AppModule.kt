package site.learnfastacademy.app.di

import android.content.Context
import androidx.room.Room
import androidx.work.WorkManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import site.learnfastacademy.app.data.local.LfaDatabase
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton
    fun db(@ApplicationContext ctx: Context): LfaDatabase =
        Room.databaseBuilder(ctx, LfaDatabase::class.java, "learnfastacademy.db")
            .addMigrations(LfaDatabase.MIGRATION_1_2)
            .build()

    @Provides fun downloads(db: LfaDatabase) = db.downloads()
    @Provides fun reader(db: LfaDatabase) = db.reader()
    @Provides fun videoResume(db: LfaDatabase) = db.videoResume()
    @Provides fun submissions(db: LfaDatabase) = db.submissions()
    @Provides fun uploads(db: LfaDatabase) = db.uploads()
    @Provides fun cache(db: LfaDatabase) = db.cache()
    @Provides fun examDrafts(db: LfaDatabase) = db.examDrafts()

    @Provides @Singleton
    fun workManager(@ApplicationContext ctx: Context): WorkManager = WorkManager.getInstance(ctx)
}
