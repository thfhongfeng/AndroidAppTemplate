package com.pine.tool.request;

import androidx.annotation.NonNull;

import java.util.HashMap;

public interface IDynamicParamBuilder {
    @NonNull
    HashMap<String, String> build();
}
