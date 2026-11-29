package com.daemon.ghostnet.core.identity

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.daemon.ghostnet.core.mesh.PublicCrypto
import com.daemon.ghostnet.core.mesh.StoredMeshCrypto
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MeshCryptoPersistenceTest {
    @Test fun persistedKeysSignDecryptAndProtectLocalMessageBodies() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        assertNotEquals("com.daemon.ghostnet",context.packageName)
        val directory=File(context.cacheDir,"mesh-crypto-${UUID.randomUUID()}")
        val provider=TinkIdentityKeyProvider(directory)
        try {
            provider.generate();val crypto=StoredMeshCrypto(provider);val identity=crypto.identity()
            val body="private fixture text".toByteArray();val contextBytes="test-message-context".toByteArray()
            val encrypted=PublicCrypto.encrypt(identity,body,contextBytes)
            val local=crypto.sealLocal(body,contextBytes)
            assertFalse(String(local).contains("private fixture text"))
            val restored=StoredMeshCrypto(TinkIdentityKeyProvider(directory))
            assertArrayEquals(body,restored.decrypt(encrypted,contextBytes));assertArrayEquals(body,restored.openLocal(local,contextBytes))
            assertTrue(PublicCrypto.verify(identity,contextBytes,restored.sign(contextBytes)))
            local[local.lastIndex]=(local.last().toInt() xor 1).toByte()
            assertNotNull(try{restored.openLocal(local,contextBytes);null}catch(e:java.security.GeneralSecurityException){e})
        } finally { provider.delete();directory.deleteRecursively() }
    }
}
