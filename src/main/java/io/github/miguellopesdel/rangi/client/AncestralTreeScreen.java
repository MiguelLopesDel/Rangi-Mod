package io.github.miguellopesdel.rangi.client;

import io.github.miguellopesdel.rangi.germination.AncestralManagement;
import io.github.miguellopesdel.rangi.network.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import java.util.UUID;

public final class AncestralTreeScreen extends Screen {
    private CompoundTag state;
    private int wood;
    private boolean mindPane;
    private String filter="";
    private Button woodButton,convertButton;
    private java.util.List<net.minecraft.world.item.Item> filtered(){return AncestralManagement.woodTypes().stream().filter(i->i.getDescription().getString().toLowerCase(java.util.Locale.ROOT).contains(filter.toLowerCase(java.util.Locale.ROOT))).toList();}
    private void refreshWood(){
        var types=AncestralManagement.woodTypes();var options=filtered();
        if(!options.isEmpty()&&!options.contains(types.get(Math.min(wood,types.size()-1))))wood=types.indexOf(options.get(0));
        woodButton.active=convertButton.active=!options.isEmpty();
        woodButton.setMessage(options.isEmpty()?Component.translatable("rangi.ancestral.no_wood"):Component.translatable("rangi.ancestral.wood_type",types.get(wood).getDescription()));
    }
    public AncestralTreeScreen(CompoundTag state){super(Component.translatable("rangi.ancestral.title"));this.state=state.copy();}
    public void receive(CompoundTag next){if(next.getUUID("id").equals(state.getUUID("id"))){state=next.copy();rebuildWidgets();}}
    private void action(int action,int value){RangiNetwork.CHANNEL.sendToServer(new AncestralActionPacket(state.getUUID("id"),action,value));}
    @Override protected void init(){
        int left=width/2-150,y=height/2-18;
        if(mindPane){initMind(left,y);return;}
        String[] flags={"growthPaused","terrain","creatures","regeneration","redirect","illuminate"};
        int[] actions={0,1,2,3,4,8};
        for(int i=0;i<flags.length;i++){
            final int action=actions[i];boolean on=i==0?!state.getBoolean(flags[i]):state.getBoolean(flags[i]);
            addRenderableWidget(Button.builder(Component.translatable("rangi.ancestral.control."+i,Component.translatable(on?"options.on":"options.off")),b->action(action,0)).bounds(left+i%2*154,y+i/2*24,148,20).build());
        }
        addRenderableWidget(Button.builder(Component.translatable("rangi.ancestral.short_harvest",state.getInt("fruit")),b->action(5,0)).bounds(left,y+72,98,20).build());
        addRenderableWidget(Button.builder(Component.translatable("rangi.ancestral.reshape"),b->action(9,0)).bounds(left+102,y+72,98,20).build());
        addRenderableWidget(Button.builder(Component.translatable("rangi.ancestral.mind"),b->{mindPane=true;rebuildWidgets();}).bounds(left+204,y+72,98,20).build());
        var search=new net.minecraft.client.gui.components.EditBox(font,left,y+100,302,20,Component.translatable("rangi.ancestral.search_wood"));
        search.setHint(Component.translatable("rangi.ancestral.search_wood"));search.setValue(filter);
        search.setResponder(text->{filter=text;refreshWood();});addRenderableWidget(search);
        woodButton=addRenderableWidget(Button.builder(Component.empty(),b->{
            var types=AncestralManagement.woodTypes();var options=filtered();if(options.isEmpty())return;
            int current=options.indexOf(types.get(wood));wood=types.indexOf(options.get(Math.floorMod(current+(hasShiftDown()?-1:1),options.size())));refreshWood();
        }).bounds(left,y+124,302,20).build());
        convertButton=addRenderableWidget(Button.builder(Component.translatable("rangi.ancestral.convert"),b->action(6,wood)).bounds(left,y+148,302,20).build());
        addRenderableWidget(Button.builder(Component.translatable("rangi.ancestral.locate_entry"),b->action(10,0)).bounds(left,y+176,148,20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"),b->onClose()).bounds(left+154,y+176,148,20).build());refreshWood();
    }
    private void initMind(int left,int y){
        addRenderableWidget(Button.builder(Component.translatable("rangi.ancestral.request_room"),b->action(11,0)).bounds(left,y+12,302,20).build());
        addRenderableWidget(Button.builder(Component.translatable("rangi.ancestral.reshape"),b->action(9,0)).bounds(left,y+40,302,20).build());
        addRenderableWidget(Button.builder(Component.translatable("rangi.ancestral.locate_entry"),b->action(10,0)).bounds(left,y+68,302,20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.back"),b->{mindPane=false;rebuildWidgets();}).bounds(left,y+108,302,20).build());
    }
    @Override public void render(GuiGraphics graphics,int mouseX,int mouseY,float partial){
        renderBackground(graphics);int top=height/2-132,left=width/2-154;
        graphics.fill(left-8,top-8,left+318,height/2+180,0xE015241B);
        graphics.drawCenteredString(font,title,width/2,top,0x7EEF9B);
        String[] lines={
            Component.translatable("rangi.ancestral.size",state.getInt("diameter"),state.getInt("tier"),state.getInt("growth")).getString(),
            Component.translatable("rangi.ancestral.resources",state.getLong("biomass"),state.getLong("offense")).getString(),
            Component.translatable("rangi.ancestral.health",(long)state.getDouble("life"),(long)state.getDouble("maxLife")).getString(),
            Component.translatable("rangi.ancestral.seed_health",(long)state.getDouble("seedLife"),(long)state.getDouble("maxSeedLife")).getString(),
            Component.translatable("rangi.ancestral.seed_position",BlockPos.of(state.getLong("seed")).getX(),BlockPos.of(state.getLong("seed")).getY(),BlockPos.of(state.getLong("seed")).getZ()).getString(),
            Component.translatable("rangi.ancestral.consumed",state.getLong("blocks"),state.getLong("entities"),state.getInt("merges")).getString(),
            Component.translatable("rangi.ancestral.knowledge",state.getInt("knowledge"),state.getInt("potency")).getString(),
            Component.translatable("rangi.ancestral.protect_hint").getString()
        };
        if(mindPane){var mind=state.getCompound("mind");lines=new String[]{
            Component.translatable("rangi.ancestral.priority."+mind.getInt("priority")).getString(),
            Component.translatable("rangi.ancestral.profile."+mind.getInt("profile")).getString(),
            Component.translatable("rangi.ancestral.reserve.water",mind.getLong("water")).getString(),
            Component.translatable("rangi.ancestral.reserve.minerals",mind.getLong("minerals")).getString(),
            Component.translatable("rangi.ancestral.reserve.vegetation",mind.getLong("vegetation")).getString(),
            Component.translatable("rangi.ancestral.reserve.hunt",mind.getLong("hunt")).getString(),
            Component.translatable("rangi.ancestral.rooms",mind.getInt("rooms"),state.getInt("roomCapacity")).getString(),
            Component.translatable(mind.getBoolean("habitatBlocked")?"rangi.ancestral.room_protected":"rangi.ancestral.protect_hint").getString()
        };}
        for(int i=0;i<lines.length;i++)graphics.drawCenteredString(font,lines[i],width/2,top+18+i*12,0xDDEADC);
        super.render(graphics,mouseX,mouseY,partial);
    }
    @Override public void onClose(){action(7,0);super.onClose();}
    @Override public boolean isPauseScreen(){return false;}
}
