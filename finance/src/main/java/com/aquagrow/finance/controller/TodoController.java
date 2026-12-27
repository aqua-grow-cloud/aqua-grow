package com.aquagrow.finance.controller;

import com.aquagrow.finance.dto.TodoResponse;
import com.aquagrow.finance.service.TodoService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** What the farm still has to do. */
@RestController
@RequestMapping("/api/to-do")
@RequiredArgsConstructor
public class TodoController {

    private final TodoService todos;

    @GetMapping
    public List<TodoResponse> list() {
        return todos.list();
    }
}
