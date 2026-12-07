package cc.ysocial.shared.dm

import dev.whyoleg.cryptography.CryptographyProvider

internal actual val rsaProvider: CryptographyProvider get() = CryptographyProvider.Default
