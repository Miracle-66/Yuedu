import { useEffect, useRef } from "react";
import "./settingDialog.css";
import { useAppStore } from "../../../store/useAppStore";
import { Trans } from "react-i18next";
import GeneralSetting from "../../../containers/settings/generalSetting";
import PluginSetting from "../../../containers/settings/pluginSetting";
import ReadingSetting from "../../../containers/settings/readingSetting";
import AppearanceSetting from "../../../containers/settings/appearanceSetting";
import AboutSetting from "../../../containers/settings/aboutSetting";
import DataSetting from "../../../containers/settings/dataSetting";
import AISetting from "../../../containers/settings/aiSetting";
import BackgroundSetting from "../../../containers/settings/backgroundSetting";
import FontSetting from "../../../containers/settings/fontSetting";
import ChapterSetting from "../../../containers/settings/chapterSetting";
import TextSetting from "../../../containers/settings/textSetting";
import MoreSetting from "../../../containers/settings/moreSetting";
import ShortcutSetting from "../../../containers/settings/shortcutSetting";

type Page = { title:string; parent:string; icon?:string; view:React.ReactNode };
const pages:Record<string,Page> = {
  general:{title:'通用',parent:'general',icon:'icon-setting',view:<GeneralSetting/>},
  reading:{title:'阅读与排版',parent:'reading',icon:'icon-bookshelf-line',view:<ChapterSetting/>},
  data:{title:'书库管理',parent:'data',icon:'icon-archive',view:<DataSetting section="library"/>},
  progress:{title:'阅读进度',parent:'progress',icon:'icon-convert-text',view:<DataSetting section="progress"/>},
  transfer:{title:'局域网传书',parent:'transfer',icon:'icon-internet',view:<DataSetting section="transfer"/>},
  more:{title:'高级',parent:'more',icon:'icon-more',view:<MoreSetting/>},
  shortcut:{title:'快捷键',parent:'general',view:<ShortcutSetting/>},
  windows:{title:'阅读窗口',parent:'general',view:<ReadingSetting/>},
  about:{title:'关于',parent:'general',view:<AboutSetting/>},
  background:{title:'背景图片',parent:'reading',view:<BackgroundSetting/>},
  font:{title:'字体管理',parent:'reading',view:<FontSetting/>},
  appearance:{title:'界面与封面',parent:'general',view:<AppearanceSetting/>},
  imports:{title:'导入与删除',parent:'data',view:<GeneralSetting group="library"/>},
  text:{title:'显示替换规则',parent:'reading',view:<TextSetting/>},
  cleanup:{title:'净化副本',parent:'data',view:<DataSetting section="cleanup"/>},
  backup:{title:'快照与导入导出',parent:'data',view:<DataSetting section="backup"/>},
  cache:{title:'缓存与重置',parent:'data',view:<DataSetting section="cache"/>},
  host:{title:'本机托管',parent:'progress',view:<DataSetting section="host"/>},
  legacy:{title:'旧版同步',parent:'more',view:<DataSetting section="legacy"/>},
  plugins:{title:'插件',parent:'more',view:<PluginSetting/>},
  ai:{title:'AI 服务',parent:'more',view:<><GeneralSetting group="ai"/><AISetting/></>},
};
const SettingDialog = () => {
  const mode = useAppStore(s=>s.manager.settingMode);
  const go = useAppStore(s=>s.handleSettingMode);
  const close = useAppStore(s=>s.handleSetting);
  const plugins = useAppStore(s=>s.handleFetchPlugins);
  const id = mode === 'chapter' ? 'reading' : mode;
  const page = Object.hasOwn(pages,id) ? pages[id] : undefined;
  const root = page?.parent;
  const content = useRef<HTMLDivElement>(null);
  useEffect(()=>{
    content.current?.scrollTo(0,0);
    if (id === 'plugins') plugins();
  },[id,plugins]);
  const links = Object.entries(pages).filter(([key,p])=>p.parent===root && key!==root);
  return <div className="setting-dialog-container">
    <div className="setting-dialog-sidebar">
      <div className="setting-dialog-sidebar-title"><Trans>Setting</Trans></div>
      <div className="setting-dialog-sidebar-group">
        {Object.entries(pages).filter(([key,p])=>key===p.parent).map(([key,p])=>
          <div key={key} className={'setting-dialog-sidebar-item'+(root===key?' active':'')} onClick={()=>go(key)}>
            <span className={'setting-dialog-sidebar-icon '+p.icon}/>{p.title}
          </div>)}
      </div>
    </div>
    <div className="setting-dialog-main">
      <div className="setting-dialog-main-header">{page?.title || '设置'}</div>
      <div className="setting-close-container" onClick={()=>{close(false);go('general')}}><span className="icon-close setting-close"/></div>
      <div className="setting-dialog-info" ref={content}>
        {links.length>0 && <div style={{display:'flex',flexWrap:'wrap',columnGap:18,rowGap:4,margin:'0 25px 16px',fontSize:14,borderBottom:'1px solid #8884'}}>
          {[[root!,pages[root!]] as const,...links].map(([key,p])=><button type="button" key={key}
            aria-pressed={key===id} style={{color:'inherit',font:'inherit',cursor:'pointer',border:0,background:'transparent',padding:'6px 0',borderBottom:key===id?'2px solid currentColor':'2px solid transparent'}}
            onClick={()=>go(key)}>{key==='reading'?'TXT 分章':key==='data'?'书库位置':key==='progress'?'同步设置':key==='general'?'常规':key==='more'?'隐私与网络':p.title}</button>)}
        </div>}
        <div key={id}>{page?.view ?? '当前版本未启用此功能'}</div>
      </div>
    </div>
  </div>;
};
export default SettingDialog;
