import 'dart:async';
import 'dart:convert';

import 'package:flutter/services.dart' show MethodChannel, StandardMessageCodec;
import 'package:material_ui/material_ui.dart';

import '../config/api_config.dart';

/// 地图上的一个标记点。
class BaiduMapMarker {
  const BaiduMapMarker({
    required this.username,
    required this.name,
    required this.shortName,
    required this.latitude,
    required this.longitude,
    required this.color,
    this.isSelf = false,
  });

  /// 业务标识；自己固定为 `__self__`。
  final String username;
  final String name;
  final String shortName;
  final double latitude;
  final double longitude;
  final String color;
  final bool isSelf;

  Map<String, Object> toJson() => {
    'username': username,
    'name': name,
    'shortName': shortName,
    'latitude': latitude,
    'longitude': longitude,
    'color': color,
    'isSelf': isSelf,
  };
}

/// 对原生地图视图的指令入口。
class BaiduMapController {
  MethodChannel? _channel;

  void _attach(MethodChannel channel) => _channel = channel;

  void _detach() => _channel = null;

  Future<void> updateMarkers(List<BaiduMapMarker> markers) async {
    final channel = _channel;
    if (channel == null) return;
    try {
      await channel.invokeMethod<void>(
        'updateMarkers',
        jsonEncode(markers.map((e) => e.toJson()).toList()),
      );
    } catch (_) {
      // 地图尚未就绪 / 已销毁：忽略
    }
  }

  Future<void> center(
    double latitude,
    double longitude, {
    int zoom = 15,
  }) async {
    final channel = _channel;
    if (channel == null) return;
    try {
      await channel.invokeMethod<void>('setCenter', {
        'latitude': latitude,
        'longitude': longitude,
        'zoom': zoom,
      });
    } catch (_) {
      // 地图尚未就绪 / 已销毁：忽略
    }
  }
}

/// 原生 WebView + 百度 H5 地图。
///
/// 只在 Android 使用；其他平台由调用方回退到位置示意面板。
/// 地图脚本使用 Web 端同一套百度 JS API 与 AK，坐标沿用 BD09。
class BaiduMapView extends StatefulWidget {
  const BaiduMapView({
    super.key,
    required this.controller,
    required this.markers,
    required this.onReady,
    required this.onMarkerTap,
    required this.onError,
  });

  final BaiduMapController controller;
  final List<BaiduMapMarker> markers;
  final VoidCallback onReady;
  final ValueChanged<String> onMarkerTap;
  final ValueChanged<String> onError;

  @override
  State<BaiduMapView> createState() => _BaiduMapViewState();
}

class _BaiduMapViewState extends State<BaiduMapView> {
  MethodChannel? _channel;
  bool _ready = false;

  @override
  void didUpdateWidget(covariant BaiduMapView oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (_ready) {
      unawaited(widget.controller.updateMarkers(widget.markers));
    }
  }

  void _onPlatformViewCreated(int id) {
    final channel = MethodChannel('eim/map_webview_$id');
    _channel = channel;
    widget.controller._attach(channel);
    channel.setMethodCallHandler((call) async {
      switch (call.method) {
        case 'onMapReady':
          if (!mounted) return null;
          _ready = true;
          widget.onReady();
          await widget.controller.updateMarkers(widget.markers);
          break;
        case 'onMarkerTap':
          final username = call.arguments?.toString() ?? '';
          if (username.isNotEmpty) widget.onMarkerTap(username);
          break;
        case 'onMapError':
          final message = call.arguments?.toString();
          if (mounted) {
            widget.onError(
              message == null || message.isEmpty ? '地图加载失败' : message,
            );
          }
          break;
      }
      return null;
    });
  }

  @override
  void dispose() {
    _channel?.setMethodCallHandler(null);
    widget.controller._detach();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return AndroidView(
      viewType: 'eim/map_webview',
      creationParams: <String, String>{
        'html': _buildHtml(),
        'baseUrl': _mapBaseUrl(),
      },
      creationParamsCodec: const StandardMessageCodec(),
      onPlatformViewCreated: _onPlatformViewCreated,
    );
  }

  String _mapBaseUrl() {
    final uri = Uri.tryParse(ApiConfig.baseUrl);
    if (uri == null || uri.host.isEmpty) return 'https://localhost/';
    final port = uri.hasPort && uri.port != 0 ? ':${uri.port}' : '';
    return 'https://${uri.host}$port/';
  }

  String _buildHtml() {
    // 与 Web 端 baidu-map-loader.js 使用同一个 AK；如后续申请移动端 AK，
    // 可通过 --dart-define=EIM_BAIDU_MAP_AK=xxx 覆盖。
    const ak = String.fromEnvironment(
      'EIM_BAIDU_MAP_AK',
      defaultValue: 'x4zwPoVdcDLikk6831TfkGLLPJqQQGpz',
    );
    return '''
<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
<meta name="referrer" content="origin">
<style>
  html,body,#map{width:100%;height:100%;margin:0;padding:0;overflow:hidden;background:#EFF5FF;}
</style>
<script>window.BMAP_PROTOCOL='https';</script>
<script src="https://api.map.baidu.com/getscript?type=webgl&v=1.0&ak=$ak&services="></script>
</head>
<body>
<div id="map"></div>
<script>
var map=null, overlays={}, ready=false, failed=false, centered=false;
var pendingMarkers=null, bootAt=Date.now();
function bridge(){return window.EimBridge||null;}
function fail(msg){failed=true;try{if(bridge())bridge.onMapError(String(msg||'地图加载失败'));}catch(e){}}
function init(){
  if(ready||failed) return;
  if(!window.BMapGL){
    if(Date.now()-bootAt>12000){fail('地图加载失败，请检查 AK 或网络');return;}
    setTimeout(init,120);
    return;
  }
  try{
    map=new BMapGL.Map('map');
    map.centerAndZoom(new BMapGL.Point(116.404,39.915),11);
    map.enableScrollWheelZoom(true);
    map.addControl(new BMapGL.ScaleControl());
    ready=true;
    try{if(bridge())bridge.onMapReady();}catch(e){}
    if(pendingMarkers){var p=pendingMarkers;pendingMarkers=null;setMarkers(p);}
  }catch(e){fail('地图初始化失败: '+e);}
}
function iconFor(item){
  var c=document.createElement('canvas');c.width=32;c.height=32;
  var ctx=c.getContext('2d');
  ctx.beginPath();ctx.arc(16,16,14,0,Math.PI*2);
  ctx.fillStyle=item.color||'#4285F4';ctx.fill();
  ctx.strokeStyle='#ffffff';ctx.lineWidth=2;ctx.stroke();
  var txt=String(item.shortName||item.name||'?').substring(0,1).toUpperCase();
  ctx.font='bold 14px Arial';ctx.fillStyle='#ffffff';ctx.textAlign='center';ctx.textBaseline='middle';
  ctx.fillText(txt,16,16);
  return new BMapGL.Icon(c.toDataURL(), new BMapGL.Size(32,32));
}
function setMarkers(json){
  if(!ready){pendingMarkers=json;return;}
  var list=[];try{list=JSON.parse(json)||[];}catch(e){return;}
  Object.keys(overlays).forEach(function(k){try{map.removeOverlay(overlays[k]);}catch(e){}});
  overlays={};
  var selfPt=null;
  list.forEach(function(item){
    var lng=Number(item.longitude),lat=Number(item.latitude);
    if(!isFinite(lng)||!isFinite(lat))return;
    var pt=new BMapGL.Point(lng,lat);
    var marker=new BMapGL.Marker(pt,{icon:iconFor(item)});
    marker.addEventListener('click',(function(username){return function(){
      try{if(bridge())bridge.onMarkerTap(username);}catch(e){}
    };})(String(item.username||'')));
    map.addOverlay(marker);
    overlays[String(item.username||'')]=marker;
    if(item.isSelf)selfPt=pt;
  });
  if(selfPt&&!centered){centered=true;map.centerAndZoom(selfPt,15);}
}
function centerMap(lng,lat,zoom){
  if(!ready){setTimeout(function(){centerMap(lng,lat,zoom);},300);return;}
  try{map.centerAndZoom(new BMapGL.Point(Number(lng),Number(lat)),Number(zoom)||15);}catch(e){}
}
init();
</script>
</body>
</html>
''';
  }
}
