package com.smartling.marketo.sdk.rest.command.v2.fragment;

import org.junit.Test;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public class CloneFragmentTest
{
    private static final String FRAGMENT_ID = "abc123";
    private static final String NEW_NAME = "test-fragment-copy";
    private static final int FOLDER_ID = 2622;

    @Test
    public void shouldTargetCloneEndpointWithAssetIdNewNameAndFolder()
    {
        CloneFragment command = new CloneFragment(FRAGMENT_ID, NEW_NAME, FOLDER_ID);

        Map<String, Object> newAsset = new LinkedHashMap<>();
        newAsset.put("name", NEW_NAME);
        Map<String, Object> appData = new LinkedHashMap<>();
        appData.put("folderId", FOLDER_ID);
        newAsset.put("appData", appData);
        Map<String, Object> expectedBody = new LinkedHashMap<>();
        expectedBody.put("assetId", FRAGMENT_ID);
        expectedBody.put("newAsset", newAsset);

        assertThat(command.getPath()).isEqualTo("/asset/v2/fragment/clone");
        assertThat(command.getMethod()).isEqualTo("JSON_POST");
        assertThat(command.getHeaders()).isEqualTo(Collections.singletonMap("x-app-type", "marketo"));
        assertThat(command.getParameters()).isEmpty();
        assertThat(command.getBody()).isEqualTo(expectedBody);
        assertThat(command.getResultType().getTypeName())
                .isEqualTo("java.util.List<com.smartling.marketo.sdk.domain.v2.fragment.FragmentV2>");
    }
}
