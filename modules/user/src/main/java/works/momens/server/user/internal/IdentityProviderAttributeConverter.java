package works.momens.server.user.internal;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import works.momens.server.user.IdentityProvider;

@Converter
class IdentityProviderAttributeConverter implements AttributeConverter<IdentityProvider, String> {

  @Override
  public String convertToDatabaseColumn(IdentityProvider provider) {
    return provider.value();
  }

  @Override
  public IdentityProvider convertToEntityAttribute(String value) {
    return IdentityProvider.from(value).orElseThrow();
  }
}
