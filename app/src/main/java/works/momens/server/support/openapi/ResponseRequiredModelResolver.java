package works.momens.server.support.openapi;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.introspect.BeanPropertyDefinition;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.core.jackson.ModelResolver;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.media.Schema;
import java.lang.reflect.Type;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 스키마를 생성하면서 각 property가 직렬화 결과에서 언제 빠지는지를 스키마 이름별로 기록하는 {@link ModelResolver}.
 *
 * <p>빠지는 조건은 {@code @JsonInclude}로 판단합니다. 런타임 Jackson은 기본 포함 규칙을 바꾸지 않아 {@code ALWAYS}이므로, 애너테이션이
 * 없는 property는 값이 null이어도 키가 항상 나옵니다. swagger-core가 쓰는 ObjectMapper의 기본 포함 규칙은 런타임과 다를 수 있어 읽지
 * 않습니다. 기록은 요청과 응답을 구분하지 않으며, 응답 스키마에만 적용하는 일은 {@link ResponseRequiredCustomizer}가 맡습니다.
 */
class ResponseRequiredModelResolver extends ModelResolver {

  /** property가 직렬화 결과에서 빠지는 조건. */
  enum Omission {
    /** 항상 나옵니다. */
    NEVER,
    /** 값이 null일 때만 빠집니다. */
    WHEN_NULL,
    /** 값이 null이거나 비어 있을 때 빠집니다. */
    WHEN_NULL_OR_EMPTY
  }

  /**
   * 스키마 이름별 생략 조건. springdoc은 converter를 JVM 전역인 {@code ModelConverters}에 클래스당 하나만 등록하므로, 컨텍스트가
   * 여럿이면 스키마를 만든 resolver와 customizer가 받은 resolver가 다른 인스턴스일 수 있습니다. 생략 조건은 Java 타입만으로 정해지므로 인스턴스가
   * 아닌 클래스에 기록하고, 스키마를 만들 때마다 덮어씁니다.
   */
  private static final Map<String, Map<String, Omission>> OMISSIONS_BY_SCHEMA =
      new ConcurrentHashMap<>();

  ResponseRequiredModelResolver(ObjectMapper mapper) {
    super(mapper);
    openapi31(true);
  }

  @Override
  public Schema resolve(
      AnnotatedType annotatedType, ModelConverterContext context, Iterator<ModelConverter> next) {
    Schema schema = super.resolve(annotatedType, context, next);
    String schemaName = definedSchemaName(schema, context);
    if (schemaName != null) {
      OMISSIONS_BY_SCHEMA.put(schemaName, omissions(annotatedType.getType()));
    }
    return schema;
  }

  /** property 이름별로 직렬화 결과에서 빠지는 조건을 돌려줍니다. 이 resolver가 만들지 않은 스키마면 비어 있습니다. */
  static Optional<Map<String, Omission>> omissions(String schemaName) {
    return Optional.ofNullable(OMISSIONS_BY_SCHEMA.get(schemaName));
  }

  /** 반환한 스키마가 컴포넌트로 정의한 스키마이거나 그 참조이면 스키마 이름을, 아니면 null을 돌려줍니다. */
  private static String definedSchemaName(Schema schema, ModelConverterContext context) {
    if (schema == null) {
      return null;
    }
    String ref = schema.get$ref();
    if (ref != null) {
      String name =
          ref.startsWith(Components.COMPONENTS_SCHEMAS_REF)
              ? ref.substring(Components.COMPONENTS_SCHEMAS_REF.length())
              : null;
      return name != null && context.getDefinedModels().containsKey(name) ? name : null;
    }
    String name = schema.getName();
    return name != null && context.getDefinedModels().get(name) == schema ? name : null;
  }

  private Map<String, Omission> omissions(Type type) {
    JavaType javaType = type instanceof JavaType resolved ? resolved : _mapper.constructType(type);
    BeanDescription beanDescription = _mapper.getSerializationConfig().introspect(javaType);
    JsonInclude.Value classInclusion =
        beanDescription.findPropertyInclusion(JsonInclude.Value.empty());
    Map<String, Omission> omissions = new HashMap<>();
    for (BeanPropertyDefinition property : beanDescription.findProperties()) {
      if (property.couldSerialize()) {
        JsonInclude.Include inclusion =
            classInclusion.withOverrides(property.findInclusion()).getValueInclusion();
        omissions.put(property.getName(), omission(inclusion, javaType, property));
      }
    }
    return Map.copyOf(omissions);
  }

  private static Omission omission(
      JsonInclude.Include inclusion, JavaType owner, BeanPropertyDefinition property) {
    return switch (inclusion) {
      case ALWAYS, USE_DEFAULTS -> Omission.NEVER;
      case NON_NULL, NON_ABSENT -> Omission.WHEN_NULL;
      case NON_EMPTY -> canBeEmpty(property) ? Omission.WHEN_NULL_OR_EMPTY : Omission.WHEN_NULL;
      default ->
          throw new IllegalStateException(
              "응답 required를 판단할 수 없는 @JsonInclude 값입니다: %s.%s (%s)"
                  .formatted(owner.getRawClass().getName(), property.getName(), inclusion));
    };
  }

  private static boolean canBeEmpty(BeanPropertyDefinition property) {
    JavaType type = property.getPrimaryType();
    return type.isContainerType() || CharSequence.class.isAssignableFrom(type.getRawClass());
  }
}
