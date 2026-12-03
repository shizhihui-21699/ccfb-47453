package com.lifting.domain;

/** 设备吊点平面坐标 m（双机抬吊时每台吊车对应一个主吊点）。 */
public record LiftPoint(String id, double x, double y) {
}
