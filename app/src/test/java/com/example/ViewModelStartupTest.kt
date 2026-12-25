package com.example

import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import com.example.ui.viewmodel.TelegriveViewModel
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = TelegriveApplication::class)
class ViewModelStartupTest {

    @Test
    fun telegriveApplicationInitializesAllDependenciesAndCreatesViewModel() {
        val app = ApplicationProvider.getApplicationContext<TelegriveApplication>()
        assertNotNull(app.partFileEngine)
        assertNotNull(app.deVantaAiClient)

        val vm = ViewModelProvider.AndroidViewModelFactory.getInstance(app)
            .create(TelegriveViewModel::class.java)
        assertNotNull(vm)
        assertNotNull(vm.deVantaModels.value)
    }
}
