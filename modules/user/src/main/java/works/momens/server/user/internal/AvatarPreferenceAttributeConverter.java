package works.momens.server.user.internal;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import works.momens.server.user.AvatarPreference;

/** {@code users.avatar_preference}에 저장되는 소문자 문자열과 {@link AvatarPreference}를 상호 변환합니다. */
@Converter
class AvatarPreferenceAttributeConverter implements AttributeConverter<AvatarPreference, String> {

  @Override
  public String convertToDatabaseColumn(AvatarPreference preference) {
    return preference.value();
  }

  @Override
  public AvatarPreference convertToEntityAttribute(String value) {
    return AvatarPreference.from(value).orElseThrow();
  }
}
