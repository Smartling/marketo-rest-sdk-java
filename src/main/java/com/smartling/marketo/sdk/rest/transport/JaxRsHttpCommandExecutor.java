package com.smartling.marketo.sdk.rest.transport;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.ImmutableSet;
import com.smartling.marketo.sdk.HasToBeMappedToJson;
import com.smartling.marketo.sdk.MarketoApiException;
import com.smartling.marketo.sdk.rest.Command;
import com.smartling.marketo.sdk.rest.ContentRejectedException;
import com.smartling.marketo.sdk.rest.FolderTypeNotSupportedException;
import com.smartling.marketo.sdk.rest.HttpCommandExecutor;
import com.smartling.marketo.sdk.rest.ObjectNotFoundException;
import com.smartling.marketo.sdk.rest.RequestLimitExceededException;
import com.smartling.marketo.sdk.rest.UpdateContentNotAllowedException;
import org.glassfish.jersey.media.multipart.FormDataMultiPart;
import org.glassfish.jersey.media.multipart.MultiPart;
import org.glassfish.jersey.media.multipart.file.StreamDataBodyPart;

import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.client.Invocation;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Form;
import jakarta.ws.rs.core.GenericType;
import jakarta.ws.rs.core.MediaType;
import java.io.ByteArrayInputStream;
import java.io.UnsupportedEncodingException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.net.URLEncoder;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;

public class JaxRsHttpCommandExecutor implements HttpCommandExecutor {
    private final static ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private static final String JSON_POST_METHOD = "JSON_POST";

    private static final Set<String> API_LIMIT_ERROR_CODES = ImmutableSet.of(
            "606",  // Rate limit
            "607",  // Daily quota
            "615"   // Concurrent request limit
    );
    private static final Set<String> UPDATE_CONTENT_NOT_ALLOWED_CODES = ImmutableSet.of("702");
    private static final String UPDATE_CONTENT_NOT_ALLOWED_PATTERN = "^Update content.*not allowed.$";

    private static final Set<String> NOT_FOUND_CODES = ImmutableSet.of("702", "710");

    private static final Set<String> FOLDER_TYPE_NOT_SUPPORTED_CODES = ImmutableSet.of(
            "711"   // Invalid folder type for email
    );

    private static final Set<String> CONTENT_REJECTED_CODES = ImmutableSet.of(
            "60019" // Content update rejected
    );

    private final String identityUrl;
    private final String restUrl;
    private final String clientId;
    private final String clientSecret;
    private final TokenProvider tokenProvider;
    private final Client client;

    /**
     * @param client the JAX-RS client; it must register {@code JacksonFeature} and {@code ObjectMapperProvider},
     *               which serialize and deserialize the JSON bodies and responses
     */
    public JaxRsHttpCommandExecutor(String identityUrl, String restUrl, String clientId, String clientSecret, TokenProvider tokenProvider, Client client) {
        this.identityUrl = identityUrl;
        this.restUrl = restUrl;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.tokenProvider = tokenProvider;
        this.client = client;
    }

    @Override
    public <T> T execute(final Command<T> command) throws MarketoApiException {
        try {
            return executeCommand(command);
        } catch (ProcessingException e) {
            throw EgressRefusals.unwrap(e);
        }
    }

    private <T> T executeCommand(final Command<T> command) throws MarketoApiException {
        ClientConnectionData clientConnectionData = new ClientConnectionData(client, identityUrl, clientId, clientSecret);
        String token = tokenProvider.authenticate(clientConnectionData).getAccessToken();

        WebTarget target = buildWebTarget(client, command);
        Invocation.Builder invocationBuilder = target.request(MediaType.APPLICATION_JSON_TYPE).header("Authorization", "Bearer " + token);
        command.getHeaders().forEach(invocationBuilder::header);
        MarketoResponse<T> marketoResponse = execute(invocationBuilder, command);

        if (marketoResponse.isSuccess()) {
            return marketoResponse.getResult();
        } else {
            throw newApiException(command, marketoResponse.getErrors());
        }
    }

    private <T> MarketoResponse<T> execute(Invocation.Builder invocationBuilder, Command<T> command) throws MarketoApiException {
        GenericType<MarketoResponse<T>> typeToken = new GenericType<MarketoResponse<T>>(createReturnType(command)) {
        };

        MarketoResponse<T> marketoResponse;
        if ("POST".equalsIgnoreCase(command.getMethod())) {
            Form form = toForm(processParameters(command.getParameters(), false));
            Entity<?> entity = Entity.entity(form, MediaType.APPLICATION_FORM_URLENCODED_TYPE.withCharset("UTF-8"));
            marketoResponse = invocationBuilder.post(entity, typeToken);
        } else if ("MULTIPART".equalsIgnoreCase(command.getMethod())) {
            MultiPart multiPartEntity = toMultipart(processParameters(command.getParameters(), false));
            Entity<?> entity = Entity.entity(multiPartEntity, multiPartEntity.getMediaType());
            marketoResponse = invocationBuilder.post(entity, typeToken);
        } else if (JSON_POST_METHOD.equalsIgnoreCase(command.getMethod())) {
            Object body = command.getBody();
            if (body == null) {
                throw new IllegalStateException("JSON_POST command has no body, path=" + command.getPath());
            }
            Entity<?> entity = Entity.entity(body, MediaType.APPLICATION_JSON_TYPE.withCharset("UTF-8"));
            marketoResponse = invocationBuilder.post(entity, typeToken);
        } else {
            marketoResponse = invocationBuilder.method(command.getMethod(), typeToken);
        }

        return marketoResponse;
    }

    private static MarketoApiException newApiException(Command<?> command, List<MarketoResponse.Error> errors) {
        Optional<MarketoResponse.Error> requestLimitError = getError(API_LIMIT_ERROR_CODES, errors);
        if (requestLimitError.isPresent()) {
            MarketoResponse.Error error = requestLimitError.get();
            return new RequestLimitExceededException(error.getCode(), description(command, error));
        }

        Optional<MarketoResponse.Error> updateContentNotAllowedError = getError(UPDATE_CONTENT_NOT_ALLOWED_CODES, errors);
        if (updateContentNotAllowedError.isPresent()) {
            MarketoResponse.Error error = updateContentNotAllowedError.get();
            if (error.getMessage().matches(UPDATE_CONTENT_NOT_ALLOWED_PATTERN)) {
                return new UpdateContentNotAllowedException(error.getCode(), description(command, error));
            }
        }

        Optional<MarketoResponse.Error> notFoundError = getError(NOT_FOUND_CODES, errors);
        if (notFoundError.isPresent()) {
            MarketoResponse.Error error = notFoundError.get();
            return new ObjectNotFoundException(error.getCode(), description(command, error));
        }

        Optional<MarketoResponse.Error> folderTypeNotSupportedError = getError(FOLDER_TYPE_NOT_SUPPORTED_CODES, errors);
        if (folderTypeNotSupportedError.isPresent()) {
            MarketoResponse.Error error = folderTypeNotSupportedError.get();
            return new FolderTypeNotSupportedException(error.getCode(), description(command, error));
        }

        Optional<MarketoResponse.Error> contentRejectedError = getError(CONTENT_REJECTED_CODES, errors);
        if (contentRejectedError.isPresent()) {
            MarketoResponse.Error error = contentRejectedError.get();
            return new ContentRejectedException(error.getCode(), description(command, error));
        }

        MarketoResponse.Error firstError = errors.get(0);
        return new MarketoApiException(firstError.getCode(), description(command, firstError));
    }

    private static Optional<MarketoResponse.Error> getError(Set<String> errorCodes, List<MarketoResponse.Error> errors) {
        return errors.stream()
                .filter(e -> errorCodes.contains(e.getCode()))
                .findFirst();
    }

    private static String description(Command<?> command, MarketoResponse.Error error) {
        return String.format("%s (%s:%s, parameters=%s)", error.getMessage(), command.getMethod(), command.getPath(), command.getParameters());
    }

    private Map<String, Object> processParameters(Map<String, Object> parameters, boolean needUrlEncode) throws MarketoApiException {

        try {
            Map<String, Object> processedParameters = new HashMap<>(parameters);
            for (Entry<String, Object> entry : processedParameters.entrySet()) {
                Object value = entry.getValue();
                Object newValue = value;
                if (value instanceof HasToBeMappedToJson) {
                    newValue = OBJECT_MAPPER.writeValueAsString(newValue);
                    if (needUrlEncode) {
                        newValue = URLEncoder.encode((String) newValue, "UTF-8");
                    }
                }
                entry.setValue(newValue);
            }
            return processedParameters;
        } catch (UnsupportedEncodingException | JsonProcessingException e) {
            throw new MarketoApiException(e.getMessage());
        }
    }

    private <T> WebTarget buildWebTarget(Client client, Command<T> command) throws MarketoApiException {
        WebTarget target = client.target(restUrl).path(command.getPath());
        if ("GET".equalsIgnoreCase(command.getMethod())) {
            for (Entry<String, Object> param : processParameters(command.getParameters(), true).entrySet()) {
                Object value = param.getValue();
                if (value instanceof Collection) {
                    // Repeat the query parameter once per element (an empty collection adds none)
                    target = target.queryParam(param.getKey(), ((Collection<?>) value).toArray());
                } else {
                    target = target.queryParam(param.getKey(), value);
                }
            }
        }

        return target;
    }

    private static Form toForm(Map<String, Object> parameters) {
        Form form = new Form();
        for (Entry<String, Object> param : parameters.entrySet()) {
            form.param(param.getKey(), param.getValue().toString());
        }

        return form;
    }

    private static MultiPart toMultipart(Map<String, Object> parameters) {
        final FormDataMultiPart multiPartEntity = new FormDataMultiPart();

        for (Entry<String, Object> param : parameters.entrySet()) {
            StreamDataBodyPart bodyPart = new StreamDataBodyPart(
                    param.getKey(),
                    new ByteArrayInputStream(param.getValue().toString().getBytes()),
                    "filename.html",
                    MediaType.TEXT_HTML_TYPE
            );

            multiPartEntity.bodyPart(bodyPart);
        }

        return multiPartEntity;
    }

    private static <T> ParameterizedType createReturnType(final Command<T> command) {
        return new ParameterizedType() {
            @Override
            public Type[] getActualTypeArguments() {
                return new Type[] { command.getResultType() };
            }

            @Override
            public Type getRawType() {
                return MarketoResponse.class;
            }

            @Override
            public Type getOwnerType() {
                return MarketoResponse.class;
            }
        };
    }
}
