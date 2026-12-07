package cc.ysocial.shared.dm

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.providers.openssl3.Openssl3

// Apple's provider rejects OAEP labels ("Associated data inclusion is not supported").
internal actual val rsaProvider: CryptographyProvider get() = CryptographyProvider.Openssl3
