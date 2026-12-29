package works.momens.server.user;

import java.util.Optional;

public enum IdentityProvider {
  GOOGLE("google"),
  APPLE("apple");

  private final String value;

  IdentityProvider(String value) {
    this.value = value;
  }

  public static Optional<IdentityProvider> from(String value) {
    for (IdentityProvider provider : values()) {
      if (provider.value.equals(value)) {
        return Optional.of(provider);
      }
    }
    return Optional.empty();
  }

  public String value() {
    return value;
  }
}
