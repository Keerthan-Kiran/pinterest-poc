package com.bloomsocial.pinterest.dto;

/** A section within a board. Optional on a Pin — most boards have none. */
public record PinterestBoardSectionResponse(String id, String name) {
}
