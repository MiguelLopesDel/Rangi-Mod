package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.network.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** A server-backed atlas, architecture library and territory panel; no chat commands. */
public final class LimboManagementScreen extends Screen {
    private CompoundTag state;
    private int tab,left,top,panelWidth,ticks,entityPage,libraryPage,regionPage;
    private final String[] target={"0","65","0"},a={"0","65","0"},b={"0","65","0"};
    private String name="",filter="";
    private boolean awaiting;
    private Runnable confirmation;
    private String confirmationText="",error="";
    private final List<Button> entityButtons=new ArrayList<>();
    private static final String[] TABS={"Viagem","Entidades","Base","Oficina","Versões","Proteção"};
    public LimboManagementScreen(CompoundTag state) {
        super(Component.translatable("rangi.screen.limbo_management"));this.state=state;
        set(target,BlockPos.of(state.getLong("position")));set(a,BlockPos.of(state.getLong("a")));set(b,BlockPos.of(state.getLong("b")));
    }
    public static void receive(CompoundTag next,boolean open) {
        Minecraft mc=Minecraft.getInstance();if(mc.level==null)return;
        if(open){mc.setScreen(new LimboManagementScreen(next));return;}
        if(mc.screen instanceof LimboManagementScreen screen) {
            int oldCount=screen.state.getList("saves",Tag.TAG_COMPOUND).size();screen.state=next;screen.entityPage=next.getInt("page");
            for(int i=0;i<screen.entityButtons.size();i++) {
                ListTag list=next.getList("entities",Tag.TAG_COMPOUND);Button button=screen.entityButtons.get(i);button.visible=i<list.size();
                if(i<list.size())button.setMessage(Component.literal(screen.entityLabel(list.getCompound(i))));
            }
            if(screen.awaiting||oldCount!=next.getList("saves",Tag.TAG_COMPOUND).size()) {
                screen.awaiting=false;set(screen.a,BlockPos.of(next.getLong("a")));set(screen.b,BlockPos.of(next.getLong("b")));screen.rebuild();
            }
        }
    }
    private static void set(String[] fields,BlockPos p){fields[0]=""+p.getX();fields[1]=""+p.getY();fields[2]=""+p.getZ();}
    private BlockPos position(String[] fields){try{return new BlockPos(Integer.parseInt(fields[0].trim()),Integer.parseInt(fields[1].trim()),Integer.parseInt(fields[2].trim()));}catch(NumberFormatException e){throw new IllegalArgumentException("Use coordenadas inteiras em X, Y e Z.");}}
    private void rebuild(){clearWidgets();init();}
    @Override protected void init() {
        panelWidth=Math.min(860,width-20);left=(width-panelWidth)/2;top=10;entityButtons.clear();
        int tw=(panelWidth-24)/6;
        for(int i=0;i<TABS.length;i++){final int selected=i;Button button=button(TABS[i],left+12+i*tw,top+34,tw-4,()->{tab=selected;error="";confirmation=null;rebuild();});button.active=tab!=i;}
        if(confirmation!=null){button("Confirmar",left+20,top+136,130,()->{Runnable task=confirmation;confirmation=null;task.run();rebuild();});button("Cancelar",left+160,top+136,130,()->{confirmation=null;rebuild();});return;}
        int y=top+76;
        switch(tab) {
            case 0 -> travel(y);
            case 1 -> entities(y);
            case 2 -> base(y);
            case 3 -> workshop(y);
            case 4 -> library(y);
            case 5 -> protection(y);
            default -> { }
        }
        if(state.getBoolean("busy"))button("Interromper operação",left+panelWidth-180,height-38,165,()->send(LimboActionPacket.Action.CANCEL,"","",BlockPos.ZERO,BlockPos.ZERO,0,false,false));
    }
    private Button button(String text,int x,int y,int w,Runnable run){return addRenderableWidget(Button.builder(Component.literal(text),v->{try{error="";run.run();}catch(IllegalArgumentException e){error=e.getMessage();}}).bounds(x,y,w,20).build());}
    private EditBox field(String value,int x,int y,int w,java.util.function.Consumer<String> changed) {
        EditBox box=new EditBox(font,x,y,w,20,Component.empty());box.setMaxLength(48);box.setValue(value);box.setResponder(changed);addRenderableWidget(box);return box;
    }
    private void coordinates(String[] fields,int x,int y,int w) {
        int part=(w-14)/3;
        for(int i=0;i<3;i++){final int index=i;field(fields[i],x+i*(part+7),y,part,s->fields[index]=s);}
    }
    private void travel(int y) {
        coordinates(target,left+20,y+16,panelWidth-220);
        button("Teleportar",left+panelWidth-185,y+16,165,()->send(LimboActionPacket.Action.TELEPORT,"","",position(target),BlockPos.ZERO,0,false,false));
        button("Voltar à base",left+20,y+48,160,()->sendSimple(LimboActionPacket.Action.HOME));
        ListTag islands=state.getList("islands",Tag.TAG_COMPOUND);int w=(panelWidth-50)/2;
        for(int i=0;i<islands.size();i++){final int index=i;BlockPos p=BlockPos.of(islands.getCompound(i).getLong("pos"));button("Ilha "+(i+1)+" · "+p.toShortString(),left+20+(i%2)*(w+10),y+94+(i/2)*26,w,()->send(LimboActionPacket.Action.ISLAND,"","",BlockPos.ZERO,BlockPos.ZERO,index,false,false));}
    }
    private String entityLabel(CompoundTag n) {
        String status=n.getBoolean("loaded")?"presente":n.getBoolean("player")?"offline":"chunk distante";
        return font.plainSubstrByWidth(n.getString("name"),Math.max(80,panelWidth-340))+" · "+(int)Math.floor(n.getDouble("x"))+", "+(int)Math.floor(n.getDouble("y"))+", "+(int)Math.floor(n.getDouble("z"))+" · "+status;
    }
    private void entities(int y) {
        field(filter,left+20,y,panelWidth-150,s->filter=s);
        button("Buscar",left+panelWidth-120,y,100,()->{entityPage=0;refresh(true);});
        // Fixed row callbacks read the latest server response, never a stale entity ID.
        ListTag list=state.getList("entities",Tag.TAG_COMPOUND);
        for(int i=0;i<8;i++){final int row=i;Button bt=button(i<list.size()?entityLabel(list.getCompound(i)):"",left+20,y+32+i*23,panelWidth-40,()->{
            ListTag current=state.getList("entities",Tag.TAG_COMPOUND);if(row<current.size())send(LimboActionPacket.Action.ENTITY,"",current.getCompound(row).getUUID("id").toString(),BlockPos.ZERO,BlockPos.ZERO,0,false,false);
        });bt.visible=i<list.size();entityButtons.add(bt);}
        button("Anterior",left+20,y+224,90,()->{entityPage=Math.max(0,entityPage-1);refresh(true);});
        button("Próxima",left+120,y+224,90,()->{entityPage=Math.min(state.getInt("pages")-1,entityPage+1);refresh(true);});
    }
    private void base(int y) {
        field(name,left+20,y+75,panelWidth-40,s->name=s);
        button("Salvar snapshot da base",left+20,y+105,(panelWidth-50)/2,()->send(LimboActionPacket.Action.CAPTURE_MAIN,name,"",BlockPos.ZERO,BlockPos.ZERO,0,false,false));
        button("Recriar versão original",left+30+(panelWidth-50)/2,y+105,(panelWidth-50)/2,()->confirm("Substituir a arquitetura pela versão original da base?",()->sendSimple(LimboActionPacket.Action.REBUILD_MAIN)));
        button("Escolher outra versão salva",left+20,y+137,panelWidth-40,()->{tab=4;rebuild();});
    }
    private void workshop(int y) {
        coordinates(a,left+20,y+18,panelWidth-185);button("A: bloco na mira",left+panelWidth-150,y+18,130,()->sendSimple(LimboActionPacket.Action.CORNER_A));
        coordinates(b,left+20,y+62,panelWidth-185);button("B: bloco na mira",left+panelWidth-150,y+62,130,()->sendSimple(LimboActionPacket.Action.CORNER_B));
        field(name,left+20,y+105,panelWidth-40,s->name=s);
        int w=(panelWidth-50)/2;
        button("Salvar construção para copiar",left+20,y+137,w,()->capture(false));button("Snapshot desta área",left+30+w,y+137,w,()->capture(true));
        button("Proteger esta área",left+20,y+165,w,()->send(LimboActionPacket.Action.PROTECT,name,"",position(a),position(b),0,false,false));
        button("Definir como base principal",left+30+w,y+165,w,()->confirm("Mudar a região principal? O registro original será redefinido.",()->send(LimboActionPacket.Action.DEFINE_MAIN,"","",position(a),position(b),0,false,false)));
    }
    private void capture(boolean snapshot){send(LimboActionPacket.Action.CAPTURE,name,"",position(a),position(b),0,snapshot,false);}
    private void library(int y) {
        coordinates(target,left+20,y+16,panelWidth-40);
        ListTag saves=state.getList("saves",Tag.TAG_COMPOUND);int rows=Math.max(1,Math.min(5,(height-y-112)/34));libraryPage=Math.min(libraryPage,Math.max(0,(saves.size()-1)/rows));
        for(int i=0;i<rows;i++) {
            int index=libraryPage*rows+i;if(index>=saves.size())break;CompoundTag save=saves.getCompound(index);String id=save.getString("id");boolean snapshot=save.getBoolean("snapshot");int row=y+55+i*34;
            button(snapshot?"Restaurar":"Colar",left+panelWidth-190,row,92,()->confirm(snapshot?"Restaurar esta versão na posição original?":"Colar a construção nas coordenadas escolhidas?",()->send(snapshot?LimboActionPacket.Action.RESTORE:LimboActionPacket.Action.PASTE,"",id,position(target),BlockPos.ZERO,0,false,false)));
            button("Excluir",left+panelWidth-90,row,70,()->confirm("Excluir permanentemente esta versão salva?",()->send(LimboActionPacket.Action.DELETE,"",id,BlockPos.ZERO,BlockPos.ZERO,0,true,false)));
        }
        button("Anterior",left+20,y+62+rows*34,90,()->{libraryPage=Math.max(0,libraryPage-1);rebuild();});button("Próxima",left+120,y+62+rows*34,90,()->{libraryPage=Math.min(Math.max(0,(saves.size()-1)/rows),libraryPage+1);rebuild();});
    }
    private void protection(int y) {
        ListTag regions=state.getList("regions",Tag.TAG_COMPOUND);int rows=Math.max(1,Math.min(4,(height-y-90)/51));regionPage=Math.min(regionPage,Math.max(0,(regions.size()-1)/rows));
        int w=(panelWidth-120)/2;
        for(int i=0;i<rows;i++){int index=regionPage*rows+i;if(index>=regions.size())break;CompoundTag r=regions.getCompound(index);String id=r.getString("id");boolean visitors=r.getBoolean("visitors"),entities=r.getBoolean("entities");int row=y+24+i*51;
            button("Visitantes: "+(visitors?"podem construir":"protegido"),left+20,row,w,()->send(LimboActionPacket.Action.PERMISSIONS,"",id,BlockPos.ZERO,BlockPos.ZERO,0,!visitors,entities));
            button("Entidades: "+(entities?"podem alterar":"protegido"),left+30+w,row,w,()->send(LimboActionPacket.Action.PERMISSIONS,"",id,BlockPos.ZERO,BlockPos.ZERO,0,visitors,!entities));
            if(!id.equals("main"))button("Remover",left+panelWidth-80,row,60,()->confirm("Remover a proteção desta região?",()->send(LimboActionPacket.Action.DELETE,"",id,BlockPos.ZERO,BlockPos.ZERO,0,false,false)));
        }
        button("Anterior",left+20,y+32+rows*51,90,()->{regionPage=Math.max(0,regionPage-1);rebuild();});button("Próxima",left+120,y+32+rows*51,90,()->{regionPage=Math.min(Math.max(0,(regions.size()-1)/rows),regionPage+1);rebuild();});
    }
    private void confirm(String text,Runnable action){confirmationText=text;confirmation=action;rebuild();}
    private void sendSimple(LimboActionPacket.Action action){send(action,"","",BlockPos.ZERO,BlockPos.ZERO,0,false,false);}
    private void send(LimboActionPacket.Action action,String text,String id,BlockPos a,BlockPos b,int page,boolean flag,boolean other){awaiting=true;RangiNetwork.CHANNEL.sendToServer(new LimboActionPacket(action,text,id,a,b,page,flag,other));}
    private void refresh(boolean rebuild){if(rebuild)awaiting=true;RangiNetwork.CHANNEL.sendToServer(new LimboActionPacket(LimboActionPacket.Action.REFRESH,filter,"",BlockPos.ZERO,BlockPos.ZERO,entityPage,false,false));}
    @Override public void tick(){super.tick();if(++ticks%20==0)refresh(false);}
    @Override public boolean isPauseScreen(){return false;}
    private void text(GuiGraphics g,String value,int y,int color){g.drawString(font,font.plainSubstrByWidth(value,panelWidth-40),left+20,y,color,false);}
    @Override public void render(GuiGraphics g,int mouseX,int mouseY,float delta) {
        renderBackground(g);g.fill(left,top,left+panelWidth,height-10,0xF0121822);g.fill(left,top,left+panelWidth,top+3,0xFF9AD5BD);
        g.drawString(font,title,left+16,top+14,0xE1F1EC,false);g.drawString(font,"Dono: "+state.getString("owner"),left+panelWidth-180,top+15,0xA9B7CC,false);
        int y=top+76;
        if(confirmation!=null){text(g,confirmationText,top+80,0xFFE1A0);text(g,"Apenas a arquitetura muda; inventários não voltam no tempo.",top+101,0xBAC8DB);text(g,"No sobrevivência, blocos recriados consomem materiais. Sem drops na substituição.",top+116,0xBAC8DB);}
        else switch(tab) {
            case 0 -> {text(g,"Destino · X / Y / Z",y,0xAFBED2);text(g,"Ilhas próximas da sua base",y+78,0x9AD5BD);}
            case 1 -> text(g,"Página "+(entityPage+1)+" / "+state.getInt("pages")+" · "+state.getInt("total")+" entidades"+(state.getBoolean("indexing")?" · indexando chunks distantes…":""),y+251,0xAFBED2);
            case 2 -> {
                text(g,"A primeira versão salva registra a forma original da base.",y,0xD5E5DE);text(g,"Versões posteriores ficam disponíveis na biblioteca.",y+17,0xAFBED2);
                text(g,"Baús e máquinas: conteúdo atual preservado quando o bloco permanece.",y+37,0xAFBED2);text(g,"Esvazie contêineres antes de substituí-los. Itens nunca são copiados.",y+52,0xAFBED2);
                text(g,"Nome da versão",y+63,0x9AD5BD);
            }
            case 3 -> {text(g,"Canto A · X / Y / Z",y,0xAFBED2);text(g,"Canto B · X / Y / Z",y+44,0xAFBED2);text(g,"Nome da construção ou versão",y+89,0x9AD5BD);text(g,"A mira seleciona blocos a até 128 m; sem alvo, usa sua posição.",y+197,0xAFBED2);}
            case 4 -> {
                text(g,"Destino da cópia · snapshots usam a posição original",y,0xAFBED2);
                ListTag saves=state.getList("saves",Tag.TAG_COMPOUND);int rows=Math.max(1,Math.min(5,(height-y-112)/34));
                for(int i=0;i<rows;i++){int index=libraryPage*rows+i;if(index>=saves.size())break;CompoundTag s=saves.getCompound(index);String stamp=DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(s.getLong("created")));
                    g.drawString(font,font.plainSubstrByWidth(s.getString("name"),panelWidth-230),left+20,y+55+i*34,0xE1F1EC,false);
                    g.drawString(font,(s.getBoolean("snapshot")?"Snapshot":"Construção")+" · "+stamp,left+20,y+66+i*34,0xAFBED2,false);
                }
                if(saves.isEmpty())text(g,"Nenhuma versão salva. Comece pela Base ou pela Oficina.",y+65,0xAFBED2);
            }
            case 5 -> {
                ListTag rs=state.getList("regions",Tag.TAG_COMPOUND);int rows=Math.max(1,Math.min(4,(height-y-90)/51));
                for(int i=0;i<rows;i++){int index=regionPage*rows+i;if(index>=rs.size())break;CompoundTag r=rs.getCompound(index);text(g,r.getString("name")+" · "+BlockPos.of(r.getLong("min")).toShortString()+" → "+BlockPos.of(r.getLong("max")).toShortString(),y+8+i*51,0xD5E5DE);}
                text(g,"Inclui monstros, explosões e alterações ambientais. O dono pode construir.",height-65,0xAFBED2);
            }
            default -> { }
        }
        text(g,error.isEmpty()?state.getString("progress"):error,height-25,error.isEmpty()?0x9AD5BD:0xFF9898);
        super.render(g,mouseX,mouseY,delta);
    }
}
