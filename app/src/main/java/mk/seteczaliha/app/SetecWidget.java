package mk.seteczaliha.app;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
public final class SetecWidget extends AppWidgetProvider {
 static void refresh(Context context){
  AppWidgetManager manager=AppWidgetManager.getInstance(context);
  if(manager!=null)new SetecWidget().onUpdate(context,manager,manager.getAppWidgetIds(new android.content.ComponentName(context,SetecWidget.class)));
 }
 @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids){
  for(int id:ids){
   RemoteViews views=new RemoteViews(context.getPackageName(),R.layout.setec_widget);
   if(Aurora.enabled(context)){
    views.setInt(R.id.widget_root,"setBackgroundResource",R.drawable.widget_aurora);
    views.setTextColor(R.id.widget_search,Aurora.LILAC);
    views.setTextColor(R.id.widget_scan,Aurora.MINT);
   }else{
    views.setInt(R.id.widget_root,"setBackgroundResource",R.drawable.setec_widget_bg);
    views.setTextColor(R.id.widget_search,0xFFFFFFFF);
    views.setTextColor(R.id.widget_scan,0xFFB9DDFF);
   }
   views.setOnClickPendingIntent(R.id.widget_search,action(context,"widget_search",1));
   views.setOnClickPendingIntent(R.id.widget_scan,action(context,"smart_scan",2));
   manager.updateAppWidget(id,views);
  }
 }
 private PendingIntent action(Context context,String action,int code){
  Intent intent=new Intent(context,MainActivity.class).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);
  return PendingIntent.getActivity(context,code,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
 }
}