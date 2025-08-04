package tenksteps.publicapi

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Paths

object CryptoHelper {

  @Throws(Exception::class)
  fun publicKey(): String {
    return read("public_key.pem")
  }

  @Throws(Exception::class)
  fun privateKey(): String {
    return read("private_key.pem")
  }

  private fun read(file: String): String {
    var path = Paths.get("public-api", file)
    if(!Files.exists(path)) {
      path = Paths.get("..", "public-api", file)
    }
    return Files.readAllLines(path, StandardCharsets.UTF_8).joinToString("\n")
  }
}
