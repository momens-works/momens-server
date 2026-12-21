package works.momens.server.support.openapi;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import org.springdoc.core.customizers.OpenApiCustomizer;
import works.momens.server.support.openapi.ResponseRequiredModelResolver.Omission;

/**
 * 응답에서 참조하는 스키마의 {@code required}와 nullable 표시를 실제 직렬화 결과에 맞춥니다.
 *
 * <p>직렬화 결과에 항상 나오는 property는 required로 선언합니다. {@code @JsonInclude}로 빠질 수 있는 property는 optional로
 * 두고, 값이 없으면 키가 빠지므로 타입에서 {@code null}을 뺍니다. {@code NON_NULL}인 property는 스키마에 nullable 표시가 없으면
 * null이 되지 않는 것으로 보고 required로 선언합니다. 요청 스키마의 required는 검증 애너테이션으로 정해지므로 건드리지 않습니다.
 */
class ResponseRequiredCustomizer implements OpenApiCustomizer {

  private static final String NULL_TYPE = "null";

  @Override
  public void customise(OpenAPI openApi) {
    if (openApi.getPaths() == null
        || openApi.getComponents() == null
        || openApi.getComponents().getSchemas() == null) {
      return;
    }
    Map<String, Schema> schemas = openApi.getComponents().getSchemas();
    List<Operation> operations =
        openApi.getPaths().values().stream()
            .flatMap(pathItem -> pathItem.readOperations().stream())
            .toList();
    Set<String> requestSchemaNames =
        reachableSchemaNames(
            schemas,
            operations.stream()
                .map(Operation::getRequestBody)
                .filter(Objects::nonNull)
                .map(requestBody -> requestBody.getContent()));
    Set<String> responseSchemaNames =
        reachableSchemaNames(
            schemas,
            operations.stream()
                .map(Operation::getResponses)
                .filter(Objects::nonNull)
                .flatMap(responses -> responses.values().stream())
                .map(response -> response.getContent()));

    for (String schemaName : responseSchemaNames) {
      if (requestSchemaNames.contains(schemaName)) {
        throw new IllegalStateException("요청과 응답이 같은 스키마를 쓰면 응답 required를 정할 수 없습니다: " + schemaName);
      }
      applyResponseRequired(schemaName, schemas.get(schemaName));
    }
  }

  private static void applyResponseRequired(String schemaName, Schema<?> schema) {
    Map<String, Schema> properties = schema.getProperties();
    if (properties == null || properties.isEmpty()) {
      return;
    }
    Map<String, Omission> omissions =
        ResponseRequiredModelResolver.omissions(schemaName)
            .orElseThrow(
                () -> new IllegalStateException("직렬화 규칙을 알 수 없는 응답 스키마입니다: " + schemaName));
    List<String> required = new ArrayList<>();
    properties.forEach((propertyName, property) -> {
      Omission omission = omissions.get(propertyName);
      if (omission == null) {
        throw new IllegalStateException(
            "직렬화되지 않는 응답 스키마 property입니다: %s.%s".formatted(schemaName, propertyName));
      }
      boolean isOmittable =
          switch (omission) {
            case NEVER -> false;
            case WHEN_NULL -> isNullable(property);
            case WHEN_NULL_OR_EMPTY -> true;
            case UNSUPPORTED ->
                throw new IllegalStateException(
                    "생략 조건을 판단할 수 없는 @JsonInclude 값입니다: %s.%s".formatted(schemaName, propertyName));
            default -> throw new IllegalStateException("알 수 없는 생략 조건입니다: " + omission);
          };
      if (isOmittable) {
        removeNullType(schemaName, propertyName, property);
      } else {
        required.add(propertyName);
      }
    });
    schema.setRequired(required.isEmpty() ? null : required);
  }

  private static boolean isNullable(Schema<?> property) {
    return hasNullType(property)
        || Stream.of(property.getOneOf(), property.getAnyOf())
            .filter(Objects::nonNull)
            .flatMap(List::stream)
            .anyMatch(ResponseRequiredCustomizer::hasNullType);
  }

  private static boolean hasNullType(Schema<?> schema) {
    return schema.getTypes() != null && schema.getTypes().contains(NULL_TYPE);
  }

  /**
   * 빠질 수 있는 property는 빠질 때만 값이 없으므로 null 값이 오지 않습니다. null 표현은 타입 목록의 {@code null}이거나, 객체 참조를
   * {@code @Nullable}로 표시했을 때 생기는 {@code oneOf: [참조, null]}입니다.
   */
  private static void removeNullType(String schemaName, String propertyName, Schema<?> property) {
    if (hasNullType(property)) {
      property.getTypes().remove(NULL_TYPE);
      if (property.getTypes().isEmpty()) {
        // 객체 참조에 nullable = true를 지정하면 {$ref, type: null}로 생성되어, null을 지우면 빈 타입 목록이 남는다.
        property.setTypes(null);
      }
      return;
    }
    List<Schema> branches = property.getOneOf();
    if (branches != null && branches.stream().anyMatch(ResponseRequiredCustomizer::hasNullType)) {
      List<Schema> nonNullBranches =
          branches.stream().filter(branch -> !hasNullType(branch)).toList();
      if (branches.size() == 2
          && nonNullBranches.size() == 1
          && nonNullBranches.getFirst().get$ref() != null) {
        property.setOneOf(null);
        property.set$ref(nonNullBranches.getFirst().get$ref());
        return;
      }
    }
    if (isNullable(property)) {
      throw new IllegalStateException(
          "null 표현을 뺄 수 없는 응답 스키마 property입니다: %s.%s".formatted(schemaName, propertyName));
    }
  }

  private static Set<String> reachableSchemaNames(
      Map<String, Schema> schemas, Stream<Content> contents) {
    Deque<Schema> pending = new ArrayDeque<>();
    contents
        .filter(Objects::nonNull)
        .flatMap(content -> content.values().stream())
        .map(MediaType::getSchema)
        .filter(Objects::nonNull)
        .forEach(pending::add);
    Set<String> names = new HashSet<>();
    while (!pending.isEmpty()) {
      Schema<?> schema = pending.pop();
      String ref = schema.get$ref();
      if (ref != null && ref.startsWith(Components.COMPONENTS_SCHEMAS_REF)) {
        String name = ref.substring(Components.COMPONENTS_SCHEMAS_REF.length());
        if (names.add(name) && schemas.containsKey(name)) {
          pending.push(schemas.get(name));
        }
      }
      children(schema).forEach(pending::push);
    }
    return names;
  }

  private static List<Schema> children(Schema<?> schema) {
    List<Schema> children = new ArrayList<>();
    if (schema.getProperties() != null) {
      children.addAll(schema.getProperties().values());
    }
    Stream.of(schema.getAllOf(), schema.getAnyOf(), schema.getOneOf(), schema.getPrefixItems())
        .filter(Objects::nonNull)
        .forEach(children::addAll);
    if (schema.getItems() != null) {
      children.add(schema.getItems());
    }
    if (schema.getNot() != null) {
      children.add(schema.getNot());
    }
    if (schema.getAdditionalProperties() instanceof Schema<?> additionalProperties) {
      children.add(additionalProperties);
    }
    return children;
  }
}
