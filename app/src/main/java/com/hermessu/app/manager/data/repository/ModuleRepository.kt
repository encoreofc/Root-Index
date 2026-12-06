package com.hermessu.app.manager.data.repository

import com.hermessu.app.manager.data.model.Module
import com.hermessu.app.manager.data.model.ModuleUpdateInfo

interface ModuleRepository {
    suspend fun getModules(): Result<List<Module>>
    suspend fun checkUpdate(module: Module): Result<ModuleUpdateInfo>
}
