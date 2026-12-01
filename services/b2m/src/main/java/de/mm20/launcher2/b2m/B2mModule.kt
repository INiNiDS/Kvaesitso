package de.mm20.launcher2.b2m

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val b2mModule = module {
    single { B2mConfigStore(androidContext()) }
    single { B2mApi(androidContext(), get()) }
    single { B2mRoot(androidContext(), get()) }
    single { B2mNotifier(androidContext()) }
    single { B2mThemeManager(androidContext(), get(), get(), get(), get()) }
    single {
        B2mRepository(
            androidContext(),
            get(),
            get(),
            get(),
            get(),
            get(),
        )
    }
}
