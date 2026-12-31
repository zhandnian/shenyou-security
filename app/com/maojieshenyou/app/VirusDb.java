package com.maojieshenyou.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.util.Log;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** 神游安全 · VirusDb。 */
public final class VirusDb {
  private static final String[][] BUILTIN = { /* 内建 16 条 + 公开 stalkerware-indicators 546 条 */
    new String[] {"com.mihuan.mz.mi", "马甲包家族"},
    new String[] {"com.ztjhuyu.hcdje.mi", "马甲包家族"},
    new String[] {"net.npxnw.pmikc", "马甲包家族"},
    new String[] {"com.kyunz.kjwdu", "马甲包家族"},
    new String[] {"com.jBERM4kzhwASILdc.oU1OFxVsSWYMNerw", "随机包名马甲"},
    new String[] {"com.lwtsj.locks", "自律锁机（锁屏劫持）"},
    new String[] {"com.suoji.daili", "锁机代理马甲"},
    new String[] {"com.lock.screen", "锁屏劫持"},
    new String[] {"com.zilv.suo", "自律锁机（变种）"},
    new String[] {"com.lockscreen.helper", "锁屏劫持辅助"},
    new String[] {"com.adware.core", "广告注入核心"},
    new String[] {"com.hijack.fake", "劫持马甲"},
    new String[] {"com.fake.update", "假系统更新"},
    new String[] {"com.trojan.helper", "木马辅助进程"},
    new String[] {"com.malware.dropper", "恶意释放器"},
    new String[] {"com.ransom.locker", "勒索锁屏"},
    new String[] {"Aktualizacja.apps", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"YWZiZDFjZTg2NTZlOGI4NDkyYWJjZDJjZDE5ZTM0Mjk.MzkwMmNhZGFiZGZhMjMyZjQzNTJkYmQ1ODg1ZjI1NzA", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"a.tck.lvmchi", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"afs.hbmoczc", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"ahmyth.mine.king.ahmyth", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"and.GuardTrial", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"and.LocatorTrial", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"android.helper.system", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"android.sys.process", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"apk.keylogger", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"apk.kgl", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"apk.kwoapsnde", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"apk.screenshotrecorder", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.EasyLogger", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.Easylogger", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.Elogger", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.childsafetytracker", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.cybrook.trackvieo", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.cybrook.trackviep", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.cybrook.trackvieq", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.cybrook.trackvier", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.cybrook.trackvies", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.cybrook.trackviet", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.cybrook.trackvieu", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.cybrook.trackviev", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.cybrook.trackview", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.cybrook.trackviex", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.cybrook.trackviey", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.cybrook.trackviez", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.cybrook.trustserv", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.everspy.ru", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.lifecircle", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.seniorsafety", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.spy24.spy24installer", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.spy24.systemwifi", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.trackview", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"app.trackview.pro", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"br.com.appfornecedor.legal", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"br.com.cloud.aplicativo", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"br.com.cloud.backup", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"br.com.daggers.gameap", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"br.com.daggers.toshtec", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"br.com.eaglespy", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"br.com.galaxys.gameap", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"br.com.gamelevel.cloudv3", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"br.com.gamelevel.playstart", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"br.com.maceda.android.antifurtow", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"br.com.monsthers.gameap", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"br.com.phonecell.cloud1", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"br.com.phonecell.go5ge", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"br.com.phonecell.maps", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"br.com.phonecell.radio", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"br.com.phonecell.services", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"br.com.rastreadordenamorado", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"br.com.sistema.aplicativo", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"bv.vemzye", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"city.russ.alltrackercorp", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"city.russ.alltrackerfamily", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"city.russ.alltrackerinstaller", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"cmf0.c3b5bm90zq.patch", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"cn.trackview.shentan", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.AwamiSolution.smartkeylogger", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.afreesmstracker.app", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.agpstracker.app", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.aif.tracksp", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.aisistem.instalao", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.aixlunro.uqfhkagb", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.aiyi.admin", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ajygpxjy.bnthtjou", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.aleghe.hatra", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.alienmanfc6.wheresmyandroid", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.amon", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.androdid.inteernet.aa21111227", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.androidlost", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.androidlost.smshandler", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ant.spymie.keylogger", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.aphonetracker.app", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.app.audiorec", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.app.call_rec_hidden", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.app.com.app.com.app.aplintal", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.app.insapp2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.app.keylogger", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.app.recorder", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.app.remote_control", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.app.spy_call_recorder", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.app.videorec", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.apps.anti_theft", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.apps.rct.CellTrackerActivity", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.apspy.app", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.as.clipboardmanager", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.as.facecapture", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.as.gpstracker", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.as.keylogger", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.as.keylogger2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.as.klogger", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.as.screenrecorder", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.as.urllogger", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ass.antitheft", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ass.ladieschildprotection", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ass.remotesecurity", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.at.wwka", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ati.client", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ati.monitor", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ati.webwatcherconsole", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.atinc.slcompanion", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.atiw.wc", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.atracker.app", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.autoforward.monitor", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.avi.scbase", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.awarenesstech.monitor", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.awarenesstech.wwpapp", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.awarenesstechnologies.sideloadedws", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.awti.slc", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.backup.tt", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.bettertomorrowapps.spyyourlovefree", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.bnahrrbc.kwexsnhl", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.brot.storage.work", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.bul.b", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.bulgakov.bug", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.bulgakov.controlphone", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.bytepioneers.coupletracker", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.bzbqbkya.hgozttiu", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.callhist.calltr", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.catrsy.jaluc", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.cellph.montrb", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.chaoqi.spyapp", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.cldprotect", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.client.requestlogs", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.cocospy", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.connection.manager", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.cryzp.leplluln", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.cycle.start.mess", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.dbzbpr.skt", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ddiutilities.monitor", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.dev4playapps.whatsdeleted", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.devspark.securityotp", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.droidwatcher", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.dromon", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.duiyun.cocospy", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.duiyun.cocospy.v2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.duiyun.fonemonitor", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.duiyun.spyic", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.duiyun.spyine", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.duiyun.spyzie", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.dy.spyzie.v4", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.elpatr.woac", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.epasufob.kybavfgt", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.epbzrqcg.syzzkuqx", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ernell.thht", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.example.ghazi.sms", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.example.hellospy", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.example.lovespy.app", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.example.openanotherapp", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.example.reverseshell2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.example.wosc.androidclient", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.eyezy.android", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.eytewqrm.wvdkgmrl", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.fbhpdsej.gnuebduy", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.femimesusu.libapasopi", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.fenced.ai", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.fhekpqbq.otlzonjx", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.fone", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.fp.backup", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.fzvsdrtb.qamlhxri", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.gcm_call_sms_tracker", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.gcm_call_sms_tracker.updated", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.gcm_call_tracker", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.gcm_celltracker", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.get.mtf", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.gh.ob", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.github.muneebwanee.dash", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.gizmoquip.smstracker", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.googleplay.settings", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.googlesettings.setting", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.greatdata", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.gss.whereismyphone", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.guest", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.gzomoyig.qwgawtaz", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.hellospy", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.hellospy.system", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.hp.vc", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.hp.vd", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.hyadesinc.curiosus", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ibm.fb", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.igyluazm.iytdhsky", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.imonitor.ainfo", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ispyoo", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ispyoo.traceyou", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.itqredn8dzrl", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.jgeuhcex.ejcxndak", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.juzyuwqt.thxxnjvf", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.jyotin.ct", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.kfhdha.fkjfgjdi", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.kids.pro", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.kids.whatsapp", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.kidsmobmon", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.laucass.androsmscontrol", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.laucass.phonecontrolenabler", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.laucass.phonecontroltarget", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.local_cell_tracker", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.local_cell_tracker_updated", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.lrvciyti.unrxnfig", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.lsdroid.cerberus", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.lsdroid.cerberus.client", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.lsdroid.cerberus.enterprise", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.lsdroid.cerberus.kids", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.lsdroid.cerberus.persona", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.lsdroid.cerberus.persona2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.lsdroid.cerberuss", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.lsdroid.lsp", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.m.service.control", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mango.findmyphone", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mango.findmyphone2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mango.findmyphone3", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.map.system", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.maxxspy", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.maxxspy.system", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.metasploit.stage", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.meuspy", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.minspy.v2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.minspy.v3", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mit.networkadapter", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mit.viptrackpro", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mnwkvijy.wzyxgrft", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mob.service.control", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mobiispy", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mobiispy.system", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mobile.asgard", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mobile.gps", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mobile.loc", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mobile.loki", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mobilefindfree", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mobileservice.sync", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mobileservices2.synchronization", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mobilespy.io", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mobiletracker", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mobiletrackerfree.secondapp", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mobiletrackerfree.www", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mobitra.todv", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mobphn.monit", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mobtr.danbel", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.monitor.phone.s0ft.phonemonitor", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.monitorchecker", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.monspap.alarm", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mophtr.td", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.moxlndmp.uhzhgzjh", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mrblue.setting", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mrbluetooth.setting", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mrecorder.callrecorder", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mrtred.setred", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mspy.lite", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mtf.d", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mtf.download", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.mxspy", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.my.spy.app", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.myappspqwddeexo", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.netowrk.service", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.nhevvtmt.thinkquo", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.nsmon.guard", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ntckdlhc.oifhnjwp", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ots.antitheft", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ots.ladieschildprotection", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ots.remotesecurity", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ots.womenchildsafety", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ownspy.android", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.panspy.android", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.phone.tracker.smsb", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.phonespector.app", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.phonetrackerofficial", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.phonetrackerofficial1", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.phtranlo.tifach", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.play.services", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.popo.analyse", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.prophoto.editor", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.protect", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.protect.download", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.psac.a.processservice", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.pser.sysutils", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.pt.bark", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.pvojpamt.tzzyqjyb", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.qwertyuiop.asdfghjkl", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.qzogle.android.jacfut", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.qzogle.xndroid.jacfup", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.qzogle.xndroid.jacfut", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.rana_aditya.child", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.realtime.spyapp", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.remote.app", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.rephko.stha", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.retina.phonesheriff", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.retina21.ms41", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.retina22.ms6", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.retinasoft.ephonetracker", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.rspl15.nanny.android", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.rspl16.nanny.android", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.rspl17.nanny.android", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.rspl18.nanny.android", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.rspl19.nanny.android", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.rspl20.nanny.android", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.rspl21.nanny.android", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.rspl22.retinaspy", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.runaki.synclogs", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.s2m", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.s2m.seas", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sa.app", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.safesecureservice", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.saloomughal.spyapp", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sap4mobile", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.saxfamqvxj", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sc.cocospy.v2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sc.fonemonitor", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sc.fonemonitor.v2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sc.minspy.v2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sc.neatspy.v2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sc.safespy.v2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sc.safespy.v3", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sc.spyic.v2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sc.spyic.v3", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sc.spyier.v2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sc.spyine.v2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sc.spyzie.v2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sc.teensafe.v2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.screentime", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sec.android.internet.im.service.im20190118", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sec.android.internet.im.service.im20190419", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sec.android.internet.im.service.im20210815", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sec.provider.mobile.android", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.selgdg.febgdsra", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.selgdg.mardsdaf", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.semantic.childcontrol", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sepfsp.jasend", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.service.mug", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.services.phone", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sev.android.systemdev", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.shadow.client.android", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.shadyspy.monitor", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.simundkarten.g4.cc.starter", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.sl360", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.smart", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.smart.guardoffline", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.smartback", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.smstra.xanris", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.snapch.monabcab", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.snapchat.trmonap", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.softalogy.thiefguard", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.soh", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.spappm_mondow.alarm", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.spapptrakapp.alarm", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.spatrakappp.alarm", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.spy2mobile", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.spy2mobile.light", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.spyapp247.system", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.spyhumanrev", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.spyic", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.spynote.software.stubspynote", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.spytoapp.system", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.spyzee", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ssurebrec", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.stmrsa.htxt", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.surebrec", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.system.settings", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.system.task", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.system.user", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.systemservice", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.tag.viptrack", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.tbntxear.vfmkjxme", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.tccplos.spth", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.telephony.android", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.tevi.walpi", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.thaxygpc.xjsjobpn", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.thecybernanny.andapp", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.thetruth", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.thewispy", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.tools.secretcamcorder", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.topspy", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.topspy.system", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.tracker.sms.mobile", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.trackerapps.whatsaptracker", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.tracking_smartphone", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.trackmyphone_pro", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.trackmyphones.livefamilytracker", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.trackmyphones.recoverphoneusingchatmessages", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.trackmyphones.tmpusingchatmessages", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.trackview", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.trackzone.kids", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.trandmon.tool", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.trphwhat.prob", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ts_settings", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ttsapp.catchcheating", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.tuner.funnelwebview", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.tutorial.instalao", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.udxlbuno.plwnnhop", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.uxgbipup.pdtvcgzc", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.uzoifhzk.qmqnpwaf", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.viewcalls.rem", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.viewsms.remb", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.virsys.tracker", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.vvt.android.syncmanager", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.w0f0", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.w1f1", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.wSpyEra", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.wb.production", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.whtrack.monit", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.wifi0", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.wifiset.service", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.wifisettings.service", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.wisemo.host.v10", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.wisemo.wsmguest.v18", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.wlset.info", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ws.sc", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ws.scli", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.wtspy.apps", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.ww.companion", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.wwtspy", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.wzogle.zndroid.yacfup", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.xhunter.client", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.xno.systemservice", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.xnspy.dashboard", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.yurpdpvxnybmlgh", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"com.zkftwsel.fqnoquuv", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"core.framework", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"core.update.framework", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"cybrook.trackview", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"dell.scream.application", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"edu.virginia.cs.cs4720.ispy", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"efexmsz.mzuooelftl", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"fka.ugsonrqogw", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"fod.loqpf", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"g.google.llc", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"googlesettings.setting", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"ifk.ghumlh", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"iiw.orqjtwbkx", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"in.servidor.service", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"in.spyapp.patanjali.android", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"inc.imonitor", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"io.github.vvb2060.packageinstaller.test", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"iqual.calculadora.pro", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"ir.spy24.updater", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"ir.spy24.wifi", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"kenkbltcf.pwpwkvdwmjk", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"lookOut.Secure", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"m.mob.control", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"m.mob.service2020", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"m.mobile.control", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"m.phone.control2020", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"m.protect.children", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"m.protect.parental", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"m.secu.children", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"m.security.parental", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"me.hawkshaw", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"med.mspy.mspy", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"mg.locations.track5", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"mhu.bylbcwc", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"mob.protect.children", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"mob.service.parental2020", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"mobile.controlparental2020", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"mobile.monitor.child2021", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"mobile.monitor.child2022", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"mobile.monitor.child2023", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"mobile.monitor.child2034", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"mobile.parental2021", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"mobile.protect.children", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"mobile.protect.children2020", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.androidcoreapp.androidbackup", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.cybrook.trackvieo", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.cybrook.trackviep", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.cybrook.trackvieq", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.cybrook.trackvier", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.cybrook.trackvies", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.cybrook.trackviet", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.cybrook.trackvieu", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.cybrook.trackviev", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.cybrook.trackview", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.cybrook.trackviex", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.cybrook.trackviey", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.cybrook.trackviez", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.cybrook.trustserv", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.delphiboardlayer.androidcoreapp", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.droid.talk218", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.homesafe", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.kidlogger.kidlogger", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.majorkernelpanic.spydroid", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.reptilicus.clientapp", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.someapp1.somecorp2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.spy24.wifi", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.system_updater_abs341", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.teslineservice.kidl5", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.trackview", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.trackview.pro", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"net.vkurhandler", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"ns.antapp.module", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"one.enix.smsforward", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"oo.ptkqyawh", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"org.alltracker.security", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"org.connecting.updived.hygeist.interplays", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"org.findmykids.app", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"org.findmykids.child", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"org.poleward.burghs.hydrotherapy.homonymously", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"org.secure.smsgps", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"org.system.kernel", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"org.traccar.client", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"org.traccar.client.hidden", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"org.urates.amirates.suffocate.chiliast", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"phone.Secure", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"pl.lidwin.letmespy", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"pl.lidwin.letmespy2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"pl.lidwin.letmespy3", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"pl.lidwin.letmespy4", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"pl.lidwin.letmespy5", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"pl.lidwin.lms", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"pl.lidwin.remote", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"pl.lidwin.remote1", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"pl.lidwin.remote2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"pl.radeal.lms4", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"pl.spyone.agent2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"ru.usafe.kid.unisafekids", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"ru.usafe.u_safe", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"ru.usafe.usafe", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"se.vkur.clientapp", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"seC.fqjx.sqBB", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"security.mobile.parental", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"service.download.app", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"stealthLight.sys", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"su.unisafe.unisafe", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"sy.slvzccd", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"system.framework", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"t.tools.app", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"tech.logsettings", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"technic.settings", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"tej.flashkeylogger", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"tej.flashkeyloggerpro", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"tej.flashkeylogges", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"tracker.mob.gps", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"tv.familynk", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"tv.familynl", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"update.service.android", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"update.service.android.installer", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"update.service.android.pynger", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"us.trackview", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"vmf.uxytqgrl", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"vn.ehkfqgvn", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"wosc.cwf", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"wosc.cwf2", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"xd.spy.app", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"yc.sysupd.client", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"yogaworkouts.dailyyoga.yogafitness", "公开库监控软件（Stalkerware IOC）"},
    new String[] {"yr.tubjypbl", "公开库监控软件（Stalkerware IOC）"},
  };
  // v4.87：不再默认信任游龙系；需要时由用户加入白名单
  private static final String[] TRUSTED = {};
  private static final String[] PREFIX_RULES = {
    "com.mihuan.mz.", "com.ztjhuyu.", "com.suoji.", "com.lockscreen.", "com.adware."
  };

  /** v4.73：本机实战击杀/捕获过的锁机样本（随机长包名家族） */
  private static final String[] KILLED_SAMPLES = {
    "com.exagdgisgdkhxkdgkdkdggidimple.lock",
    "com.examfyoyxhoxhoxhoxhidpple.lock",
    "com.exjdbrhdydgdhudhdheudhfufuhfhfhhehdhmple.lock"
  };

  /** v4.57：冒充系统/服务的标签规则 */
  private static final String[][] LABEL_RULES = {
    {"系统服务", "冒充系统服务"}, {"系统服务组件", "冒充系统服务"},
    {"系统框架", "冒充系统框架"}, {"系统核心", "冒充系统核心"},
    {"系统更新", "冒充系统更新"}, {"系统安全", "冒充系统安全"},
    {"设备管理服务", "冒充设备管理"}, {"设备管理器", "冒充设备管理"},
    {"安全服务", "冒充安全服务"}, {"手机服务", "冒充手机服务"},
    {"系统守护", "冒充系统守护"}, {"激活服务", "冒充激活服务"},
    {"服务框架", "冒充服务框架"}, {"系统组件", "冒充系统组件"},
    {"锁机", "锁机马甲"}
  };

  private static final List<String[]> EXTRA = new ArrayList();
  private static final List<String> EXTRA_PREFIX = new ArrayList();

  /** v5.44：APK 文件 SHA-256 / 签名证书 SHA-256 指纹库 */
  private static final java.util.Map<String, String> SIG_HASHES = new java.util.HashMap();

  private static final java.util.Map<String, String> SIG_CERTS = new java.util.HashMap();
  private static volatile boolean publicLoaded = false;
  // v5.47：DaJi 不再作为病毒样本；公开库由用户手动同步/导入。
  private static String dbVersion = "公开库 v1.3（2026-12-19，AssoEchap/stalkerware-indicators）";

  /** v11.2：导出病毒库包名，给 lite 做「新装+病毒库命中」判定用 */
  public static java.util.List<String> knownPackages() {
    java.util.List<String> out = new java.util.ArrayList<>();
    try {
      for (String[] row : BUILTIN) out.add(row[0]);
      for (String[] row : EXTRA) out.add(row[0]);
    } catch (Throwable ignored) {
    }
    return out;
  }

  public static class Hit {
    public String family;
    public String label;
    public int level;
    public String pkg;
    public String reason;

    public String levelText() {
      int i = this.level;
      if (i == 1) {
        return "已知病毒";
      }
      return i == 2 ? "高危疑似" : "可疑";
    }
  }

  public static String familyOf(String str) {
    String strMatchExact = matchExact(str);
    return strMatchExact != null ? strMatchExact : matchPrefix(str);
  }

  private static boolean hasPerm(PackageManager packageManager, String str, String str2) {
    try {
      PackageInfo packageInfo = packageManager.getPackageInfo(str, 4096);
      if (packageInfo.requestedPermissions != null) {
        for (String str3 : packageInfo.requestedPermissions) {
          if (str2.equals(str3)) {
            return true;
          }
        }
      }
    } catch (Throwable unused) {
    }
    return false;
  }

  /** v11.3：助手/自身/内置放行应用永不算病毒 */
  public static boolean excludedPkg(String p) {
    if (p == null) return true;
    // 精确匹配自身/开发宿主；不再用 "com.evil.lockkiller"/"dsharness" 子串即可绕过病毒库
    if ("com.maojieshenyou.app".equals(p)
        || "com.dsharnessmobile.shell".equals(p)
        || "com.local.deepseekshell.offline".equals(p)
        || "com.dsh.client".equals(p)
        || "com.deepseek.chat".equals(p)
        || "com.deepseek.app".equals(p)
        || "com.youlong.tool".equals(p)) {
      return true;
    }
    try {
      if (Whitelist.isEssential(p)) return true;
    } catch (Throwable ignored) {
    }
    return false;
  }

  public static boolean isKnownVirus(String str) {
    if (str == null || excludedPkg(str)) {
      return false;
    }
    return (matchExact(str) == null && matchPrefix(str) == null) ? false : true;
  }

  public static boolean isTrusted(String str) {
    if (str == null) {
      return false;
    }
    for (String str2 : TRUSTED) {
      if (str2.equals(str)) {
        return true;
      }
    }
    return false;
  }

  private static String labelOf(PackageManager packageManager, String str) {
    try {
      return packageManager
          .getApplicationLabel(packageManager.getApplicationInfo(str, 0))
          .toString();
    } catch (Throwable unused) {
      return str;
    }
  }

  public static boolean loadFromFile(Context context, File file) {
    if (file != null) {
      try {
        if (file.exists()) {
          return parse(streamToString(new FileInputStream(file)), "文件 " + file.getName());
        }
      } catch (Throwable unused) {
      }
    }
    return false;
  }

  public static boolean loadFromUrl(String str) {
    try {
      HttpURLConnection httpURLConnection = (HttpURLConnection) new URL(str).openConnection();
      httpURLConnection.setConnectTimeout(8000);
      httpURLConnection.setReadTimeout(8000);
      httpURLConnection.setRequestProperty("User-Agent", "MaopaiSec/4.0");
      return parse(streamToString(httpURLConnection.getInputStream()), "网址");
    } catch (Throwable unused) {
      return false;
    }
  }

  private static boolean looksRandom(String str) {
    for (String str2 : str.split("\\.")) {
      if (str2.length() >= 11) {
        int i = 0;
        int i2 = 0;
        for (int i3 = 0; i3 < str2.length(); i3++) {
          char cCharAt = str2.charAt(i3);
          if (Character.isDigit(cCharAt)) {
            i2++;
          } else if (Character.isUpperCase(cCharAt)) {
            i++;
          }
        }
        if (i >= 3) {
          return true;
        }
        if (str2.length() >= 14 && i >= 1 && i2 >= 2) {
          return true;
        }
      }
    }
    return false;
  }

  private static String matchLabel(String label) {
    if (label == null) {
      return null;
    }
    for (String[] rule : LABEL_RULES) {
      if (label.contains(rule[0])) {
        return rule[1];
      }
    }
    return null;
  }

  private static String matchPkgPattern(String pkg) {
    if (pkg == null) {
      return null;
    }
    String low = pkg.toLowerCase();
    if (low.endsWith(".lock") || low.contains(".lock.")) {
      return "锁机马甲包名";
    }
    // v5.50：不再按 com.android./com.system./com.google.system 前缀直接定罪。
    // 这些前缀里有大量正常 OEM/系统应用（例如 com.android.deskclock 时钟），
    // 误报会把正常应用显示成病毒。伪装系统仍由标签规则（系统服务/系统框架…）
    // 和签名/高危组合规则负责。
    if (low.startsWith("android.system.")) {
      return "冒充系统包名";
    }
    if (low.contains("systemservice")
        || low.contains("system_service")
        || low.contains("system-service")
        || low.contains("sysservice")) {
      return "冒充系统服务包名";
    }
    if (low.contains("lockscreen") || low.contains("lockvirus") || low.contains("locktool")) {
      return "锁机工具包名";
    }
    return null;
  }

  private static Hit make(String str, String str2, String str3, String str4, int i) {
    Hit hit = new Hit();
    hit.pkg = str;
    hit.label = str2;
    hit.family = str3;
    hit.reason = str4;
    hit.level = i;
    return hit;
  }

  private static String matchExact(String str) {
    for (String killed : KILLED_SAMPLES) {
      if (killed.equals(str)) {
        return "锁机马甲（已击杀样本）";
      }
    }
    for (String[] strArr : BUILTIN) {
      if (strArr[0].equals(str)) {
        return strArr[1];
      }
    }
    for (String[] strArr2 : EXTRA) {
      if (strArr2[0].equals(str)) {
        return strArr2[1];
      }
    }
    return null;
  }

  private static String matchPrefix(String str) {
    for (String str2 : PREFIX_RULES) {
      if (str.startsWith(str2)) {
        return "家族前缀 " + str2;
      }
    }
    for (String str3 : EXTRA_PREFIX) {
      if (str.startsWith(str3)) {
        return "外部前缀 " + str3;
      }
    }
    return null;
  }

  private static synchronized void loadPublicCache(Context c) {
    if (publicLoaded) return;
    publicLoaded = true;
    try {
      java.util.Set<String> set =
          c.getSharedPreferences("lk_prefs", 0)
              .getStringSet("public_virus_hashes", new java.util.HashSet<String>());
      for (String line : set) {
        if (line == null) continue;
        int p = line.indexOf('|');
        String h = p > 0 ? line.substring(0, p) : line;
        String fam = p > 0 ? line.substring(p + 1) : "公开库";
        if (h != null && h.length() == 64) SIG_HASHES.put(h.toLowerCase(), fam);
      }
    } catch (Throwable ignored) {
    }
  }

  /** 手动同步 MalwareBazaar 公开库；需要用户在 abuse.ch 申请免费 Auth-Key。 */
  public static String syncMalwareBazaar(Context c, String authKey) {
    if (c == null || authKey == null || authKey.trim().isEmpty()) {
      return "需要 MalwareBazaar Auth-Key（abuse.ch 免费申请）";
    }
    java.net.HttpURLConnection conn = null;
    try {
      java.net.URL url = new java.net.URL("https://mb-api.abuse.ch/api/v1/");
      conn = (java.net.HttpURLConnection) url.openConnection();
      conn.setConnectTimeout(12000);
      conn.setReadTimeout(20000);
      conn.setRequestMethod("POST");
      conn.setDoOutput(true);
      conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
      conn.setRequestProperty("Auth-Key", authKey.trim());
      java.io.OutputStream os = conn.getOutputStream();
      os.write("query=get_recent&selector=time".getBytes("UTF-8"));
      os.close();
      int code = conn.getResponseCode();
      java.io.InputStream is =
          code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
      String body = streamToString(is);
      JSONObject root = new JSONObject(body);
      String status = root.optString("query_status", "");
      if (!"ok".equals(status)) {
        return "公开库返回："
            + (status.isEmpty() ? body.substring(0, Math.min(160, body.length())) : status);
      }
      JSONArray data = root.optJSONArray("data");
      if (data == null) return "公开库没有 data 字段";
      java.util.HashSet<String> store =
          new java.util.HashSet<String>(
              c.getSharedPreferences("lk_prefs", 0)
                  .getStringSet("public_virus_hashes", new java.util.HashSet<String>()));
      int n = 0;
      for (int i = 0; i < data.length(); i++) {
        JSONObject o = data.optJSONObject(i);
        if (o == null) continue;
        String h = o.optString("sha256_hash", "").toLowerCase();
        if (h.length() != 64) continue;
        String fam = o.optString("signature", "");
        if (fam == null || fam.isEmpty()) {
          JSONArray tags = o.optJSONArray("tags");
          fam = tags != null && tags.length() > 0 ? tags.optString(0, "公开库") : "公开库";
        }
        SIG_HASHES.put(h, fam);
        store.add(h + "|" + fam);
        n++;
      }
      c.getSharedPreferences("lk_prefs", 0)
          .edit()
          .putStringSet("public_virus_hashes", store)
          .apply();
      dbVersion = "内建 + MalwareBazaar " + n + " 哈希";
      return "公开库同步成功：" + n + " 条哈希";
    } catch (Throwable t) {
      return "公开库同步失败：" + t;
    } finally {
      try {
        if (conn != null) conn.disconnect();
      } catch (Throwable ignored) {
      }
    }
  }

  private static String matchSignature(Context context, String pkg) {
    if (excludedPkg(pkg)) return null;
    // 没有任何哈希/证书库时跳过整包 APK 读取与 SHA-256，避免每次扫描全量磁盘 IO
    if (SIG_HASHES.isEmpty() && SIG_CERTS.isEmpty()) return null;
    try {
      String[] fp = ApkFingerprint.get(context, pkg);
      if (fp == null) return null;
      if (fp[0] != null && fp[0].length() == 64) {
        String fam = SIG_HASHES.get(fp[0]);
        if (fam != null) return "APK 哈希精确命中（" + fam + "）";
      }
      if (fp[1] != null && fp[1].length() == 64) {
        String fam = SIG_CERTS.get(fp[1]);
        if (fam != null) return "签名证书精确命中（" + fam + "）";
      }
    } catch (Throwable ignored) {
    }
    return null;
  }

  private static boolean parse(String str, String str2) {
    int i;
    try {
      JSONObject jSONObject = new JSONObject(str);
      String strOptString = jSONObject.optString("version", "外部");
      JSONArray jSONArrayOptJSONArray = jSONObject.optJSONArray("packages");
      if (jSONArrayOptJSONArray != null) {
        i = 0;
        for (int i2 = 0; i2 < jSONArrayOptJSONArray.length(); i2++) {
          JSONObject jSONObjectOptJSONObject = jSONArrayOptJSONArray.optJSONObject(i2);
          if (jSONObjectOptJSONObject != null) {
            String strOptString2 = jSONObjectOptJSONObject.optString("pkg", "");
            if (!strOptString2.isEmpty()) {
              EXTRA.add(
                  new String[] {strOptString2, jSONObjectOptJSONObject.optString("family", "外部库")});
              i++;
            }
          }
        }
      } else {
        i = 0;
      }
      JSONArray jSONArrayOptJSONArray2 = jSONObject.optJSONArray("prefixes");
      if (jSONArrayOptJSONArray2 != null) {
        for (int i3 = 0; i3 < jSONArrayOptJSONArray2.length(); i3++) {
          String strOptString3 = jSONArrayOptJSONArray2.optString(i3, "");
          if (!strOptString3.isEmpty()) {
            EXTRA_PREFIX.add(strOptString3);
            i++;
          }
        }
      }
      JSONArray hashes = jSONObject.optJSONArray("hashes");
      if (hashes != null) {
        for (int i4 = 0; i4 < hashes.length(); i4++) {
          Object o = hashes.opt(i4);
          String h = null, fam = "外部哈希";
          if (o instanceof JSONObject) {
            JSONObject jo = (JSONObject) o;
            h = jo.optString("sha256", "");
            fam = jo.optString("family", fam);
          } else if (o != null) {
            h = String.valueOf(o).trim();
          }
          if (h != null && h.length() == 64) {
            SIG_HASHES.put(h.toLowerCase(), fam);
            i++;
          }
        }
      }
      JSONArray certs = jSONObject.optJSONArray("certs");
      if (certs != null) {
        for (int i5 = 0; i5 < certs.length(); i5++) {
          Object o = certs.opt(i5);
          String h = null, fam = "外部证书";
          if (o instanceof JSONObject) {
            JSONObject jo = (JSONObject) o;
            h = jo.optString("sha256", "");
            fam = jo.optString("family", fam);
          } else if (o != null) {
            h = String.valueOf(o).trim();
          }
          if (h != null && h.length() == 64) {
            SIG_CERTS.put(h.toLowerCase(), fam);
            i++;
          }
        }
      }
      dbVersion =
          str2
              + " + "
              + strOptString
              + "（"
              + i
              + " 条，"
              + SIG_HASHES.size()
              + " 哈希/"
              + SIG_CERTS.size()
              + " 证书）";
      return i > 0;
    } catch (Throwable unused) {
      return parseHashText(str, str2);
    }
  }

  /** 兼容公开 CSV/TXT 哈希库：每行第一个 64 位 SHA-256 即收录。 */
  private static boolean parseHashText(String text, String source) {
    int n = 0;
    try {
      for (String line : text.split("\r?\n")) {
        if (line == null) continue;
        String t = line.trim();
        if (t.isEmpty() || t.startsWith("#") || t.startsWith("//")) continue;
        for (String part : t.split("[,;\t ]+")) {
          String h = part.trim().toLowerCase();
          if (h.length() == 64 && h.matches("[0-9a-f]{64}")) {
            SIG_HASHES.put(h, source + " 公开哈希");
            n++;
            break;
          }
        }
      }
      if (n > 0) {
        dbVersion = source + " + 公开哈希 " + n + " 条";
        return true;
      }
    } catch (Throwable ignored) {
    }
    return false;
  }

  private static void reasonPrefix(
      String str, String str2, String str3, List<Hit> list, Set<String> set) {
    list.add(make(str2, str, str3, "命中家族前缀", 1));
    set.add(str2);
  }

  private static volatile long lastScanAt = 0L;
  private static volatile List<Hit> lastScanHits = null;

  public static synchronized List<Hit> scan(Context context) {
    loadPublicCache(context);
    long nowCache = System.currentTimeMillis();
    List<Hit> cachedHits = lastScanHits;
    if (cachedHits != null && nowCache - lastScanAt < 15000L) {
      return new ArrayList<>(cachedHits);
    }
    HashSet hashSet = new HashSet();
    int size = 0;
    int i = 0;
    String string;
    Context context2 = context;
    ArrayList<Hit> arrayList = new ArrayList();
    HashSet hashSet2 = new HashSet();
    HashSet hashSet3 = new HashSet();
    int i2 = 0;
    try {
      PackageManager packageManager = context.getPackageManager();
      hashSet =
          new HashSet(
              context2
                  .getSharedPreferences("lk_prefs", 0)
                  .getStringSet("whitelist", new HashSet()));
      try {
        Set<String> setAccessibilityPackages = Risks.accessibilityPackages(context);
        HashSet hashSet4 = new HashSet();
        if (Shell.available()) {
          for (String str : Shell.run("pm list packages").split("\n")) {
            String strTrim = str.trim();
            if (strTrim.startsWith("package:")) {
              hashSet4.add(strTrim.substring(8).trim());
            }
          }
        }
        if (hashSet4.size() <= 1) {
          try {
            for (PackageInfo pi : packageManager.getInstalledPackages(0)) {
              if (pi != null && pi.packageName != null) {
                hashSet4.add(pi.packageName);
              }
            }
          } catch (Throwable ignored) {
          }
          // 部分 ROM 在无 Root 模式下 getInstalledPackages 受包可见性过滤，
          // 再合并桌面可启动应用，避免病毒扫描只剩自身 1 个。
          try {
            Intent launcher = new Intent(Intent.ACTION_MAIN);
            launcher.addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo ri : packageManager.queryIntentActivities(launcher, 0)) {
              if (ri != null && ri.activityInfo != null && ri.activityInfo.packageName != null) {
                hashSet4.add(ri.activityInfo.packageName);
              }
            }
          } catch (Throwable ignored) {
          }
        }
        size = hashSet4.size();
        try {
          Iterator it = hashSet4.iterator();
          while (true) {
            String str2 = "病毒库精确命中";
            i = 1;
            if (!it.hasNext()) {
              break;
            }
            String str3 = (String) it.next();
            if (excludedPkg(str3)) continue;
            if (!str3.equals(context.getPackageName())
                && !str3.equals("com.dsh.client")
                && !excludedPkg(str3)
                && !isTrusted(str3)
                && !hashSet.contains(str3)) {
              String strMatchExact = matchExact(str3);
              if (strMatchExact == null) {
                strMatchExact = matchPrefix(str3);
                str2 = strMatchExact != null ? "命中家族前缀" : null;
              }
              if (strMatchExact != null) {
                arrayList.add(make(str3, labelOf(packageManager, str3), strMatchExact, str2, 1));
                hashSet2.add(str3);
              }
            }
          }
          Intent intent = new Intent("android.intent.action.MAIN");
          intent.addCategory("android.intent.category.LAUNCHER");
          Iterator<ResolveInfo> it2 = packageManager.queryIntentActivities(intent, 0).iterator();
          while (it2.hasNext()) {
            ResolveInfo next = it2.next();
            if (next.activityInfo != null) {
              if (next.activityInfo.applicationInfo != null) {
                String str4 = next.activityInfo.packageName;
                if (excludedPkg(str4)) continue;
                if (!str4.equals(context.getPackageName()) && !str4.equals("com.dsh.client")) {
                  if (!hashSet2.contains(str4)) {
                    ApplicationInfo applicationInfo = next.activityInfo.applicationInfo;
                    try {
                      string = next.loadLabel(packageManager).toString();
                    } catch (Throwable unused) {
                      string = str4;
                    }
                    if (!hashSet.contains(str4)) {
                      String strMatchExact2 = matchExact(str4);
                      if (strMatchExact2 == null) {
                        String strMatchPrefix = matchPrefix(str4);
                        if (strMatchPrefix != null) {
                          reasonPrefix(string, str4, strMatchPrefix, arrayList, hashSet2);
                        } else {
                          boolean zContains = setAccessibilityPackages.contains(str4);
                          boolean zHasOverlay =
                              Risks.hasOverlay(context2, str4, applicationInfo.uid);
                          boolean zHasPerm =
                              hasPerm(
                                  packageManager,
                                  str4,
                                  "android.permission.REQUEST_INSTALL_PACKAGES");
                          boolean zHasPerm2 =
                              hasPerm(
                                  packageManager, str4, "android.permission.PACKAGE_USAGE_STATS");
                          Set<String> set = setAccessibilityPackages;
                          boolean zHasPerm3 =
                              hasPerm(
                                  packageManager, str4, "android.permission.QUERY_ALL_PACKAGES");
                          Iterator<ResolveInfo> it3 = it2;
                          if (zContains && zHasOverlay && zHasPerm) {
                            arrayList.add(make(str4, string, "高危组合", "无障碍+悬浮窗+安装应用", 2));
                          } else if (zContains && zHasPerm2 && zHasPerm3) {
                            arrayList.add(make(str4, string, "高危组合", "无障碍+使用统计+全包查询", 2));
                          } else if (looksRandom(str4)) {
                            arrayList.add(make(str4, string, "随机包名", "包名疑似马甲", 3));
                          }
                          context2 = context;
                          setAccessibilityPackages = set;
                          it2 = it3;
                          i = 1;
                        }
                      } else {
                        Set<String> set2 = setAccessibilityPackages;
                        Iterator<ResolveInfo> it4 = it2;
                        int i3 = i;
                        arrayList.add(make(str4, string, strMatchExact2, "病毒库精确命中", i3));
                        hashSet2.add(str4);
                        i = i3;
                        setAccessibilityPackages = set2;
                        it2 = it4;
                      }
                    }
                  }
                }
              }
            }
            context2 = context;
          }
          // v4.57：扫描所有已安装应用（含无启动图标的"系统服务"伪装）
          Iterator itAll = new HashSet(hashSet4).iterator();
          while (itAll.hasNext()) {
            String pkg = (String) itAll.next();
            if (pkg == null
                || pkg.equals(context.getPackageName())
                || pkg.equals("com.dsh.client")
                || isTrusted(pkg)
                || hashSet.contains(pkg)
                || hashSet2.contains(pkg)) {
              continue;
            }
            try {
              if (excludedPkg(pkg)) continue; // 助手/自身永不入库
              ApplicationInfo ai = packageManager.getApplicationInfo(pkg, 0);
              if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) {
                continue; // 只查第三方；系统应用跳过
              }
              String label = labelOf(packageManager, pkg);
              String sigFam = matchSignature(context, pkg);
              if (sigFam != null) {
                arrayList.add(make(pkg, label, sigFam, sigFam, 1));
                hashSet2.add(pkg);
                continue;
              }
              boolean hasA11y = setAccessibilityPackages.contains(pkg);
              boolean hasOverlay = Risks.hasOverlay(context, pkg, ai.uid);
              boolean hasInstall =
                  hasPerm(packageManager, pkg, "android.permission.REQUEST_INSTALL_PACKAGES");
              String labelFam = matchLabel(label);
              if (labelFam != null) {
                String reason =
                    "标签伪装："
                        + label
                        + (hasA11y ? " +无障碍" : "")
                        + (hasOverlay ? " +悬浮窗" : "")
                        + (hasInstall ? " +安装应用" : "");
                arrayList.add(
                    make(
                        pkg,
                        label,
                        labelFam,
                        reason,
                        (hasA11y || hasOverlay || hasInstall) ? 1 : 2));
                hashSet2.add(pkg);
                continue;
              }
              // v5.50：系统/日常应用白名单（com.android./com.google./com.miui. 等）
              // 不再进入“包名前缀定罪”。伪装标签已在上面先命中，不受影响。
              if (Risks.isDailyProtected(context, pkg)) {
                continue;
              }
              String pkgFam = matchPkgPattern(pkg);
              if (pkgFam != null) {
                String reason =
                    pkgFam
                        + (hasA11y ? " +无障碍" : "")
                        + (hasOverlay ? " +悬浮窗" : "")
                        + (hasInstall ? " +安装应用" : "");
                arrayList.add(
                    make(
                        pkg, label, pkgFam, reason, (hasA11y || hasOverlay || hasInstall) ? 1 : 2));
                hashSet2.add(pkg);
                continue;
              }
              if (looksRandom(pkg)) {
                arrayList.add(make(pkg, label, "随机包名", "包名疑似马甲", 3));
                hashSet2.add(pkg);
              }
            } catch (Throwable ignored) {
            }
          }
        } catch (Throwable th) {
          Log.e("LKKiller", "VirusDb.scan error", th);
        }
      } catch (Throwable ignored2) {
      }
    } catch (Throwable ignored3) {
    }
    try {
      lastScanAt = System.currentTimeMillis();
      lastScanHits = new ArrayList<>(arrayList);
    } catch (Throwable ignored) {
    }
    StringBuilder sb = new StringBuilder();
    for (Hit hit : arrayList) {
      if (sb.length() > 0) {
        sb.append(", ");
      }
      sb.append(hit.pkg);
      sb.append("(L");
      sb.append(hit.level);
      sb.append(')');
    }
    Log.i(
        "LKKiller",
        "VirusDb: total="
            + size
            + " wl="
            + hashSet.size()
            + " hits="
            + arrayList.size()
            + " -> "
            + ((Object) sb));
    return arrayList;
  }

  private static String streamToString(InputStream inputStream) throws Exception {
    BufferedReader bufferedReader = new BufferedReader(new InputStreamReader(inputStream, "UTF-8"));
    StringBuilder sb = new StringBuilder();
    while (true) {
      String line = bufferedReader.readLine();
      if (line == null) {
        bufferedReader.close();
        return sb.toString();
      }
      sb.append(line);
      sb.append('\n');
    }
  }

  public static String version() {
    return dbVersion;
  }
}
