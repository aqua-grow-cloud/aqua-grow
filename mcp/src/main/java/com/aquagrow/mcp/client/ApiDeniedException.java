package com.aquagrow.mcp.client;

/** The service refused the caller's login. */
class ApiDeniedException extends ToolUserException {

    ApiDeniedException(String message) {
        super(message);
    }
}
