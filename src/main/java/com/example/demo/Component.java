package com.example.demo;

/** ComponentCaller arkasindaki her is birimi. */
@FunctionalInterface
public interface Component {
    String execute(String operation, String payload) throws Exception;
}
