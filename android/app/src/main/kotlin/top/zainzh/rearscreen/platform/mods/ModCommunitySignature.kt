package top.zainzh.rearscreen.platform.mods

import android.util.Base64
import org.json.JSONObject
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/** Only the repository maintainer may sign a directory; Mod authors sign their own ZIPs separately. */
internal object ModCommunitySignature {
    const val MAX_INDEX_BYTES = 256 * 1024
    const val MAX_SIGNED_BYTES = 352 * 1024
    private const val FORMAT = "remrss.community.index.v1"
    private const val PUBLIC_KEY_SPKI = "MIIBojANBgkqhkiG9w0BAQEFAAOCAY8AMIIBigKCAYEA2qV9T3NMtWHu/PWyIpBLWh/76inuXV9B5iF8JT9WuPVZKr0+Zbkc0e6yzF3FEyUNjkqjAe4cE8UOVL+cC6/1uvHteKuc6MXolYqqx7+OpSqUXiSxY77CCROzAG9NlGwlyW6YbEJrVbDPu9m0k6f8+qTgOXD/JhlEUuuo8wl7XTEa2/9snECpRRvgG8AS4wferdoo15Uy/roa20z56QWr7y1Am+ibdOVMHn1OSUFaefcTxirGQ+KYgbN82FjHrzTdZqt2lQRK9gjTLkzRDZc02UWWqdufx/3Y0ImGgRT7FRTMquswbPiTzdeZloJ33BneA2QE34AsndQp1OqTIZbxpdnM2WnwvQl7BHE2Iwrzo/pHGDtGdt7Vc99/GrXabxi1Rm+ceo55f6zHAOufjQKPHCBoVmnVzfoUJHZgpKHmHiUKLz0uzhZg4KB2EypdBI3nEnrL349uEWXu9XrlztJPU7tL3SfqqlgzDRi6UWj600FnUWcsc5tWm2WJ1XSPrK1DAgMBAAE="

    val publicKey: PublicKey by lazy {
        KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.decode(PUBLIC_KEY_SPKI, Base64.NO_WRAP)))
    }

    data class Verified(val payload: ByteArray, val sequence: Long)

    internal fun signingPrefix(sequence: Long): ByteArray = "$FORMAT\u0000$sequence\u0000".toByteArray(Charsets.UTF_8)

    fun verify(bytes: ByteArray, key: PublicKey): Verified {
        require(bytes.size in 1..MAX_SIGNED_BYTES)
        val envelope = JSONObject(bytes.decodeToString(throwOnInvalidSequence = true))
        require(envelope.getString("format") == FORMAT)
        val value = envelope.get("sequence")
        require(value is Long || value is Int)
        val sequence = (value as Number).toLong()
        require(sequence > 0)
        val payload = Base64.decode(envelope.get("payload") as String, Base64.NO_WRAP)
        require(payload.size in 1..MAX_INDEX_BYTES)
        val signature = Base64.decode(envelope.get("signature") as String, Base64.NO_WRAP)
        require(signature.size in 256..512)
        val valid = Signature.getInstance("SHA256withRSA").run {
            initVerify(key)
            update(signingPrefix(sequence))
            update(payload)
            verify(signature)
        }
        require(valid) { "Invalid community catalogue signature" }
        return Verified(payload, sequence)
    }
}
