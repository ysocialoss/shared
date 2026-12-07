package cc.ysocial.shared.dm

import dev.whyoleg.cryptography.CryptographyProvider

/**
 * The provider for RSA-OAEP. The DM protocol puts a label on every key envelope, which every
 * platform's default provider supports except Apple's Security framework; iOS uses OpenSSL.
 */
internal expect val rsaProvider: CryptographyProvider
