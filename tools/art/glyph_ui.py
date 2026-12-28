"""Terminal, touch display and removable media layouts, using the native page controls."""
import numpy as np
from glyph_font import bitmap
from infinite_art import pixel as px
from infinite_art.model import save_png

STYLE = """$C = "../../Common.ui";
@Key = Button {
  @X = 0;
  @Y = 0;
  @W = 90;
  Anchor: (Left: @X, Top: @Y, Width: @W, Height: 34);
  Style: (Default: (Background: #294041), Hovered: (Background: #3c6964), Pressed: (Background: #0d2021), Sounds: $C.@ButtonSounds);
};
@Cap = Label {
  Style: (FontSize: 15, RenderBold: true, TextColor: #fff0d9, HorizontalAlignment: Center, VerticalAlignment: Center);
};
@Line = Label {
  @X = 0;
  @Y = 0;
  @W = 500;
  @H = 22;
  @Size = 15;
  @Color = #cfefe3;
  Anchor: (Left: @X, Top: @Y, Width: @W, Height: @H);
  Style: (FontSize: @Size, TextColor: @Color, VerticalAlignment: Center, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 9);
};
@Character = Label {
  @Size = 15;
  Style: (FontSize: @Size, TextColor: #e6f7ed, HorizontalAlignment: Center, VerticalAlignment: Center, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 8);
};
@PanelCell = Group {
  @X = 0;
  @Y = 0;
  @W = 10;
  @H = 19;
  Anchor: (Left: @X, Top: @Y, Width: @W, Height: @H);
  LayoutMode: Full;
};
@Field = TextField {
  @X = 0;
  @Y = 0;
  @W = 100;
  Anchor: (Left: @X, Top: @Y, Width: @W, Height: 34);
  Style: (FontSize: 15, TextColor: #fff4e0);
  PlaceholderStyle: (FontSize: 14, TextColor: #99bbaa);
  Padding: (Left: 9, Right: 8);
  Background: #102022;
};
@Well = Group {
  @X = 0;
  @Y = 0;
  Anchor: (Left: @X, Top: @Y, Width: 48, Height: 48);
  LayoutMode: Full;
  Background: #8c5b40;
  Group { Anchor: (Left: 2, Top: 2, Width: 44, Height: 44); Background: #191b24; }
  Group { Anchor: (Left: 2, Top: 44, Width: 44, Height: 2); Background: #493433; }
};
@Tray = ItemGrid {
  @X = 0;
  @Y = 0;
  @W = 48;
  @H = 48;
  @N = 1;
  Anchor: (Left: @X, Top: @Y, Width: @W, Height: @H);
  SlotsPerRow: @N;
  AreItemsDraggable: false;
  RenderItemQualityBackground: false;
  RenderEmptySlots: false;
  ShowScrollbar: false;
  Style: (SlotSize: 48, SlotIconSize: 42, SlotSpacing: 4);
};
$C.@PageOverlay {
  LayoutMode: Middle;
  Group {
    LayoutMode: Full;
    Anchor: (Width: 928, Height: 594);
    Background: #c8ada0;
    Group { Anchor: (Left: 5, Top: 5, Width: 918, Height: 584); Background: #23212b; }
    Group { Anchor: (Left: 5, Top: 5, Width: 918, Height: 4); Background: #b26530; }
    Group { Anchor: (Left: 26, Top: 5, Width: 120, Height: 4); Background: #59f8d4; }
    @Line #Title { @X = 26; @Y = 24; @W = 460; @Size = 20; @Color = #ffe6c1; }
    @Line #State { @X = 500; @Y = 25; @W = 341; @Color = #74f6d4; }
    @Key #Close { @X = 858; @Y = 18; @W = 44; @Cap { Text: "X"; } }
"""

EDITOR = """
    Group #Editor { Visible: false;
      LayoutMode: Full;
      Group { Anchor: (Left: 26, Top: 64, Width: 524, Height: 392); Background: #081b1d; }
      @Line #ProgramTitle { @X = 570; @Y = 66; @W = 118; @Color = #f2bb77; Visible: false; }
      @Key #Stage { @X = 570; @Y = 57; @W = 80; Visible: false; @Cap #StageCaption { Text: "Add file"; } }
      @Key #ClearBatch { @X = 656; @Y = 57; @W = 64; Visible: false; @Cap { Text: "Clear"; } }
      @Key #Transfer { @X = 726; @Y = 57; @W = 94; Visible: false; @Cap { Text: "Transfer"; } }
      @Key #Keys { @X = 826; @Y = 57; @W = 75; Visible: false; @Cap #KeyCaption { Text: "Keys"; } }
      Group #Program { Visible: false; LayoutMode: Full;
      @Field #Path { @X = 570; @Y = 96; @W = 331; PlaceholderText: "hello.lua"; MaxLength: 32767; }
      $C.@MultilineTextField #Source {
        @Anchor = (Left: 570, Top: 138, Width: 331, Height: 275);
        PlaceholderText: "print('Hello, workshop!')";
        MaxLength: 16384;
      }
      @Key #PageBack { @X = 570; @Y = 422; @W = 86; Visible: false; @Cap { Text: "< Back"; } }
      @Line #PageCount { @X = 671; @Y = 429; @W = 122; @Color = #f2bb77; Text: "Page 1 / 1"; }
      @Key #PageNext { @X = 799; @Y = 422; @W = 102; @Cap #NextCaption { Text: "Add page"; } }
      }
      @Field #Stroke { @X = 26; @Y = 466; @W = 148; PlaceholderText: "Type live"; MaxLength: 1024; }
      @Field #Command { @X = 182; @Y = 466; @W = 276; PlaceholderText: "Command or line"; MaxLength: 1024; }
      @Key #Send { @X = 466; @Y = 466; @W = 84; @Cap { Text: "Send"; } }
      @Key #Run { @X = 570; @Y = 466; @W = 105; Visible: false; @Cap { Text: "Run"; } }
      @Key #Save { @X = 683; @Y = 466; @W = 105; Visible: false; @Cap { Text: "Save"; } }
      @Key #Load { @X = 796; @Y = 466; @W = 105; Visible: false; @Cap { Text: "Load"; } }
      @Key #Halt { @X = 26; @Y = 518; @W = 84; @Cap { Text: "Stop"; } }
      @Key #Boot { @X = 118; @Y = 518; @W = 90; @Cap { Text: "Reboot"; } }
      @Key #Power { @X = 216; @Y = 518; @W = 96; @Cap { Text: "Power"; } }
      @Key #Cargo { @X = 320; @Y = 518; @W = 110; Visible: false; @Cap { Text: "Cargo"; } }
      @Key #NewTab { @X = 438; @Y = 518; @W = 92; Visible: false; @Cap { Text: "New tab"; } }
      @Key #NextTab { @X = 538; @Y = 518; @W = 92; Visible: false; @Cap { Text: "Next tab"; } }
      @Line #Reply { @X = 641; @Y = 524; @W = 260; @Color = #ffcf8d; }
      @Key #AutoStart { @X = 737; @Y = 551; @W = 164; Visible: false; TooltipText: "Start when this block loads, including after a server restart."; @Cap #AutoCaption { Text: "Auto-start off"; } }
      Group #ViewControls { Visible: false; LayoutMode: Full;
        @Key #PanLeft { @X = 26; @Y = 554; @W = 74; @Cap { Text: "Left"; } }
        @Key #PanRight { @X = 106; @Y = 554; @W = 74; @Cap { Text: "Right"; } }
        @Key #PanUp { @X = 186; @Y = 554; @W = 74; @Cap { Text: "Up"; } }
        @Key #PanDown { @X = 266; @Y = 554; @W = 74; @Cap { Text: "Down"; } }
        @Key #PanFollow { @X = 346; @Y = 554; @W = 102; @Cap { Text: "Follow"; } }
        @Line #ViewRange { @X = 466; @Y = 560; @W = 264; @Color = #85ebd3; }
      }
"""
def wells(x,y,cols=1,rows=1,step=52):
    # Texture atlases can fill up on a large pack. Native panels remain
    # visible and leave the ItemGrid above them in charge of every click.
    return "".join(f"      @Well {{ @X = {x+i*step}; @Y = {y+j*step}; }}\n"
                   for j in range(rows) for i in range(cols))


BAYS = """
    Group #Bays {
      LayoutMode: Full;
      Visible: false;
      @Line #Instructions { @X = 26; @Y = 90; @W = 840; @Size = 18; @Color = #ffeecc; }
      @Line { @X = 26; @Y = 158; @W = 200; @Color = #efba7b; Text: "DEVICE"; }
      @Line { @X = 405; @Y = 158; @W = 200; @Color = #efba7b; Text: "INVENTORY"; }
"""+wells(405,198,9,4)+wells(405,422,9)+"""
      @Tray #Storage { @X = 405; @Y = 198; @W = 464; @H = 204; @N = 9; }
      @Tray #Hotbar { @X = 405; @Y = 422; @W = 464; @N = 9; }
      @Key #Back { @X = 26; @Y = 500; @W = 166; Visible: false; @Cap { Text: "Terminal"; } }
      @Key #Dye { @X = 208; @Y = 500; @W = 166; Visible: false; @Cap { Text: "Dye Rover"; } }
      @Line #DyeStatus { @X = 405; @Y = 505; @W = 464; @Size = 16; @Color = #74f6d4; }
"""


def characters(key, cols, rows, left, width, height, top=68):
    """Use real fixed cells so a tap, cursor and coloured background stay together."""
    size=min(72, height//rows-2, round(width/cols*1.45))
    cells=[f"    Group #Screen{key} {{ Anchor: (Left: {left}, Top: {top}, Width: {width}, Height: {height}); LayoutMode: Full; Visible: false;\n"]
    for y in range(rows):
        for x in range(cols):
            # Match integer pixel boundaries with the normalised pointer overlay.
            x0,x1=(x*width+cols-1)//cols,((x+1)*width+cols-1)//cols
            y0,y1=(y*height+rows-1)//rows,((y+1)*height+rows-1)//rows
            token=f"{key}x{y*cols+x}"
            cells.append(f"      @PanelCell #B{token} {{ @X = {x0}; @Y = {y0}; @W = {x1-x0}; @H = {y1-y0}; @Character #C{token} {{ @Size = {size}; }} }}\n")
    return "".join(cells)+"    }\n"


def workbench(computer):
    definitions, body = computer.split("$C.@PageOverlay {", 1)
    body = body.replace("  Group {\n    LayoutMode: Full;", "  Group #Bench {\n    Visible: false; LayoutMode: Full;", 1)
    body = body.replace("@W = 460; @Size = 20;", "@W = 320; @Size = 20;", 1)
    body = body.replace("    @Key #Close", """    @Key #Resume { @X = 354; @Y = 18; @W = 104; Visible: false; @Cap { Text: "Terminal"; } }
    @Key #Close""", 1)
    return definitions+"Group {"+body


def station_page(pocket=False):
    # Only full-screen programs need a character grid and pointer surface.
    definitions = STYLE.split("$C.@PageOverlay {",1)[0]
    # Middle stacks its visible children. Only one box may occupy the
    # center. Keep the face, toolbar and focus target in that box.
    face = """
  Group #Station {
    Anchor: (Width: 746, Height: 534);
    LayoutMode: Full;
  Button #Close { Visible: false; }
  Group #Face {
    Anchor: (Left: 0, Top: 0, Width: 746, Height: 488);
    Visible: false;
    LayoutMode: Full;
    Background: #11191d;
    Group { Anchor: (Left: 6, Top: 6, Width: 734, Height: 476); Background: #081416; }
"""
    # A Pocket has an extra row. Keep every pointer directly over the
    # letter it selects, including the bottom-right one.
    key,cols,rows,w,h = (11,26,20,16,23) if pocket else (0,51,19,14,24)
    if pocket:
        face = face.replace("746","448").replace("734","436").replace("488","492").replace("476","480").replace("534","538")
    glass = characters(key,cols,rows,16,cols*w,rows*h,16)
    face += glass.replace("#Screen", "#WideScreen").replace(f"#B{key}x", f"#WideB{key}x").replace(f"#C{key}x", f"#WideC{key}x")
    for y in range(rows):
        face += f'    @Line #WideRow{y} {{ @X = 16; @Y = {16+y*h}; @H = {h}; @W = {cols*w}; @Size = 20; }}\n'
    for y in range(rows):
        for x in range(cols):
            cell=51*y+(2*x if pocket else x)
            face += f'    Button #Point{cell} {{ Anchor: (Left: {16+x*w}, Top: {16+y*h}, Width: {w}, Height: {h}); }}\n'
    face += """
  }
  Group #Lip {
    Anchor: (Left: 0, Top: 488, Width: 746, Height: 46);
    Visible: false;
    LayoutMode: Full;
    Background: #11191d;
    Group { Anchor: (Left: 6, Top: 0, Width: 734, Height: 1); Background: #355054; }
    Group { Anchor: (Left: 16, Top: 20, Width: 6, Height: 6); Background: #5bf8c9; }
    @Line #Prompt { @X = 32; @Y = 12; @W = 134; @Color = #a3cabf; }
    @Key #Earlier { @X = 174; @Y = 6; @W = 62; TooltipText: "Previous command or suggestion   (Shift+Tab or !!)"; @Cap { Text: "Prev"; } }
    @Key #Later { @X = 240; @Y = 6; @W = 62; TooltipText: "Next command or suggestion   (!+)"; @Cap { Text: "Next"; } }
    @Key #Complete { @X = 306; @Y = 6; @W = 104; TooltipText: "Finish typing a suggestion   (;;)"; @Cap { Text: "Complete"; } }
    @Key #CopyScreen { @X = 422; @Y = 6; @W = 68; @Cap { Text: "Copy"; } }
    @Key #Tools { @X = 494; @Y = 6; @W = 68; @Cap { Text: "Tools"; } }
    @Key #HideUI { @X = 574; @Y = 6; @W = 92; Visible: false; TooltipText: "Type on the block. Click the center to restore this window."; @Cap { Text: "Hide UI"; } }
    @Key #QuickCargo { @X = 574; @Y = 6; @W = 92; Visible: false; TooltipText: "Open the Rover's inventory"; @Cap { Text: "Cargo"; } }
    @Key #Leave { @X = 670; @Y = 6; @W = 70; @Cap { Text: "Esc"; } }
  }
"""
    # The footer is the actual focusable field. Clicking it works even if
    # AutoFocus was missed. Only Lua echoes text, including masked prompts.
    face += """
  Group #KeyboardFocus {
    Anchor: (Left: 8, Top: 494, Width: 162, Height: 34);
    LayoutMode: Full;
    TextField #HistoryStop {
      Anchor: (Left: 0, Top: 0, Width: 1, Height: 1);
      MaxLength: 1;
      Style: (FontSize: 18, TextColor: #081416(0));
      Background: #081416(0);
    }
    TextField #Type {
      Anchor: (Left: 0, Top: 0, Width: 160, Height: 34);
      AutoFocus: true;
      MaxLength: 16384;
      Style: (FontSize: 18, TextColor: #081416(0));
      Background: #081416(0);
    }
    TextField #TabStop {
      Anchor: (Left: 161, Top: 0, Width: 1, Height: 1);
      MaxLength: 1;
      Style: (FontSize: 18, TextColor: #081416(0));
      Background: #081416(0);
    }
  }
"""
    if pocket:
        glass,lip=face.split("  Group #Lip {")
        lip=lip.replace("Top: 488, Width: 746", "Top: 492, Width: 448").replace("Width: 734","Width: 436")
        lip=lip[:lip.index("    @Key #Earlier")]+lip[lip.index("    @Key #CopyScreen"):]
        lip=lip[:lip.index("    @Key #HideUI")]+lip[lip.index("    @Key #Leave"):]
        lip=lip.replace("@X = 422;", "@X = 212;").replace("@X = 494;", "@X = 292;").replace("@X = 670;", "@X = 372;")
        face=glass+"  Group #Lip {"+lip.replace("Top: 494, Width: 162","Top: 498, Width: 162")
    return definitions+"Group {\n  LayoutMode: Middle;"+face+"  }\n}\n"


def prompt_page(pocket=False, hidden=False):
    # The default page only needs scrollback and a native line editor.
    # Do not instantiate a workbench or per-character hit targets here.
    width, rows, step = (448,20,23) if pocket else (746,19,24)
    face = rows*step + 32
    ui = STYLE.split("$C.@PageOverlay {",1)[0]+f"""
Group {{
  LayoutMode: Middle;
  Group #Station {{
    Anchor: (Width: {width}, Height: {face+46});
    LayoutMode: Full;
    Button #Close {{ Visible: false; }}
"""
    if hidden:
        ui += """
    Button #ShowUI { Anchor: (Left: 0, Top: 0, Width: 746, Height: 488); Visible: false; }
    Button #Leave { Visible: false; }
    Group #KeyboardFocus {
      Anchor: (Left: 6, Top: 494, Width: 162, Height: 28);
      LayoutMode: Full;
"""
    else:
        ui += f"""
    Group #Face {{
      Anchor: (Left: 0, Top: 0, Width: {width}, Height: {face});
      LayoutMode: Full;
      Background: #11191d;
      Group {{ Anchor: (Left: 6, Top: 6, Width: {width-12}, Height: {face-12}); Background: #081416; }}
      Group {{
        Anchor: (Left: 16, Top: 16, Width: {width-32}, Height: {rows*step});
        LayoutMode: Top;
"""
        for i in range(rows-1):
            ui += f"""        Label #WideRow{i} {{
          Visible: false;
          Anchor: (Height: {step});
          Style: (FontSize: 19, TextColor: #e6f7ed, VerticalAlignment: Center, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 9);
        }}
"""
        ui += f"""
        Group #KeyboardFocus {{
          Anchor: (Height: {step});
          LayoutMode: Full;
          @Line {{ @X = 0; @Y = 0; @W = 18; @H = {step}; @Size = 20; @Color = #5bf8c9; Text: ">"; }}
"""
    field = 160 if hidden else width-52
    ui += f"""
          TextField #HistoryStop {{
            Anchor: (Left: 0, Top: 0, Width: 1, Height: 1);
            MaxLength: 1;
            Style: (FontSize: 18, TextColor: #081416(0));
            Background: #081416(0);
          }}
          TextField #Type {{
            Anchor: (Left: {1 if hidden else 18}, Top: 0, Width: {field}, Height: {step});
            AutoFocus: true;
            MaxLength: 16384;
            Style: (FontSize: 19, TextColor: {"#081416(0)" if hidden else "#e6f7ed"});
            Background: #081416(0);
          }}
          TextField #TabStop {{
            Anchor: (Left: {161 if hidden else width-33}, Top: 0, Width: 1, Height: 1);
            MaxLength: 1;
            Style: (FontSize: 18, TextColor: #081416(0));
            Background: #081416(0);
          }}
        }}
"""
    if not hidden:
        ui += f"""
      }}
    }}
    Group #Lip {{
      Anchor: (Left: 0, Top: {face}, Width: {width}, Height: 46);
      LayoutMode: Full;
      Background: #11191d;
      Group {{ Anchor: (Left: 6, Top: 0, Width: {width-12}, Height: 1); Background: #355054; }}
      Group {{ Anchor: (Left: 16, Top: 20, Width: 6, Height: 6); Background: #5bf8c9; }}
      @Line #Prompt {{ @X = 32; @Y = 12; @W = {166 if pocket else 246}; @Color = #a3cabf; }}
"""
        if not pocket:
            ui += """
      @Key #Earlier { @X = 288; @Y = 6; @W = 62; TooltipText: "Previous command or suggestion"; @Cap { Text: "Prev"; } }
      @Key #Later { @X = 354; @Y = 6; @W = 62; TooltipText: "Next command or suggestion"; @Cap { Text: "Next"; } }
      @Key #HideUI { @X = 574; @Y = 6; @W = 92; Visible: false; TooltipText: "Type on the block. Click the center to restore this window."; @Cap { Text: "Hide UI"; } }
      @Key #QuickCargo { @X = 574; @Y = 6; @W = 92; Visible: false; @Cap { Text: "Cargo"; } }
"""
        ui += f"""
      Button #Complete {{ Anchor: (Left: 6, Top: 6, Width: {198 if pocket else 274}, Height: 34); TooltipText: "Complete suggestion (Tab)"; }}
      @Key #CopyScreen {{ @X = {212 if pocket else 422}; @Y = 6; @W = 68; @Cap {{ Text: "Copy"; }} }}
      @Key #Tools {{ @X = {292 if pocket else 494}; @Y = 6; @W = 68; @Cap {{ Text: "Tools"; }} }}
      @Key #Leave {{ @X = {372 if pocket else 670}; @Y = 6; @W = 70; @Cap {{ Text: "Esc"; }} }}
    }}
"""
    return ui+"  }\n}\n"


def document_page():
    return STYLE.split("$C.@PageOverlay {",1)[0]+"""
Group {
  LayoutMode: Middle;
  Group {
    Anchor: (Width: 802, Height: 538);
    LayoutMode: Full;
    Background: #101b1f;
    Group { Anchor: (Left: 0, Top: 0, Width: 802, Height: 3); Background: #59f8d4; }
    @Line #Filename { @X = 20; @Y = 14; @W = 532; @Size = 18; @Color = #9df1d3; }
    @Key #Commit { @X = 563; @Y = 8; @W = 102; Visible: false; @Cap { Text: "Save"; } }
    @Key #Done { @X = 671; @Y = 8; @W = 78; @Cap #DoneText { Text: "Back"; } }
    @Key #Close { @X = 755; @Y = 8; @W = 38; @Cap { Text: "X"; } }
    MultilineTextField #Document {
      Anchor: (Left: 10, Top: 48, Width: 782, Height: 444);
      Style: (FontSize: 17, TextColor: #dcf5ea);
      PlaceholderStyle: (FontSize: 17, TextColor: #81a7a3);
      PlaceholderText: "Type or paste a file here";
      Background: #071316;
      Padding: (Full: 12);
      ScrollbarStyle: $C.@DefaultScrollbarStyle;
      AutoFocus: true;
      MaxLength: 524289;
    }
    @Line #Notice { @X = 20; @Y = 504; @W = 764; @Color = #f7cf95; }
  }
}
"""


def panel_shapes():
    """Pixel border belongs to the outside of the wall. Adjacent panes can differ by one cell."""
    shapes=set()
    for scale in range(1,11):
        for cols in range(1,33):
            width=int((64*cols-20)/(3*scale)+0.5)
            for rows in range(1,33):
                height=int((64*rows-20)*2/(9*scale)+0.5)
                for w in (width//cols,(width+cols-1)//cols):
                    for h in (height//rows,(height+rows-1)//rows):
                        shapes.add((w,h))
    return sorted(shapes)


def reader(framed=False):
    page=STYLE+"""
    Group { Anchor: (Left: 43, Top: 81, Width: 466, Height: 463); Background: #16131b; }
    Group { Anchor: (Left: 37, Top: 76, Width: 466, Height: 462); Background: #a67954; }
    Group { Anchor: (Left: 32, Top: 70, Width: 466, Height: 462); Background: #f7e9d2; }
    Group { Anchor: (Left: 44, Top: 70, Width: 4, Height: 462); Background: #e4c4a3; }
    @Line #BookTitle { @X = 69; @Y = 82; @W = 405; @Size = 21; @Color = #773c29; }
    Group { Anchor: (Left: 69, Top: 113, Width: 396, Height: 2); Background: #c48a54; }
"""
    if framed:
        page=page.replace("Width: 466","Width: 382").replace("@W = 405","@W = 318").replace("Width: 396","Width: 313")
    step=12 if framed else 15
    for i in range(21*25):
        page+=f"    @Line #Letter{i} {{ @X = {69+step*(i%25)}; @Y = {123+(i//25)*19}; @H = 19; @Size = {14 if framed else 16}; @W = {step}; @Color = #382a2c; }}\n"
    if framed:
        return page+"""
    @Line #FrameLabel { @X = 438; @Y = 76; @W = 450; @Color = #f3bb80; Text: "DISPLAY A PRINT, FOLIO, JOURNAL OR ROVER"; }
"""+wells(438,110)+wells(438,198,9,4)+wells(438,422,9)+"""
    @Tray #Slot0 { @X = 438; @Y = 110; }
    @Key #Previous { @X = 536; @Y = 117; @W = 157; Visible: false; @Cap { Text: "Previous"; } }
    @Key #Next { @X = 709; @Y = 117; @W = 157; Visible: false; @Cap { Text: "Next"; } }
    @Key #OpenPocket { @X = 536; @Y = 117; @W = 330; Visible: false; @Cap { Text: "Open Pocket"; } }
    @Tray #Storage { @X = 438; @Y = 198; @W = 464; @H = 204; @N = 9; }
    @Tray #Hotbar { @X = 438; @Y = 422; @W = 464; @N = 9; }
    @Line #FrameHint { @X = 438; @Y = 500; @W = 458; Text: "Visitors see the page you leave open."; }
  }
}
"""
    return page+"""
    @Key #Previous { @X = 549; @Y = 78; @W = 157; Visible: false; @Cap { Text: "Previous"; } }
    @Key #Next { @X = 719; @Y = 78; @W = 157; Visible: false; @Cap { Text: "Next"; } }
    Group #Binding { Visible: false;
      LayoutMode: Full;
      @Line { @X = 549; @Y = 166; @W = 339; @Size = 19; @Color = #f3bb80; Text: "COMBINE PAGES"; }
      @Line #Other { @X = 549; @Y = 202; @W = 339; }
      @Line { @X = 549; @Y = 227; @W = 339; Text: "Uses 1 Fibre from the hotbar."; }
      @Line { @X = 549; @Y = 252; @W = 339; Text: "Each Folio holds up to 16 pages."; }
      @Key #Gather { @X = 549; @Y = 288; @W = 327; @Cap { Text: "Add pages"; } }
      @Line { @X = 549; @Y = 361; @W = 339; @Size = 19; @Color = #f3bb80; Text: "LEATHER COVER"; }
      @Line { @X = 549; @Y = 397; @W = 339; Text: "Uses 1 Fibre and 1 Leather from the hotbar."; }
      @Line { @X = 549; @Y = 422; @W = 339; Text: "Seals the pages you are holding."; }
      @Key #Bind { @X = 549; @Y = 457; @W = 327; @Cap { Text: "Bind journal"; } }
    }
    @Line #Sealed { @X = 549; @Y = 175; @W = 339; @Color = #f3bb80; Visible: false; Text: "Bound journal   /   Pages sealed"; }
    @Line #Result { @X = 549; @Y = 523; @W = 338; @Color = #f3bb80; }
  }
}
"""


def keyboard():
    result = """    Group #KeyBox {
      LayoutMode: Full;
      Visible: false;
      @Key #KeyHold { @X = 794; @Y = 96; @W = 107; @Cap #KeyHoldCaption { Text: "Hold keys"; } }
"""
    rows=[["Esc","Tab","Enter","Bksp"],["Home","Up","End","Del"],["Left","Down","Right","Ins"],
          ["PgUp","PgDn","Ctrl","Shift","Alt"],["F1","F2","F3","F4"],["F5","F6","F7","F8"],["F9","F10","F11","F12"]]
    for r,caps in enumerate(rows):
        for c,label in enumerate(caps):
            key=28 if label=="Alt" else r*4+c
            spacing=67 if len(caps)==5 else 84
            result+=f'      @Key #Key{key} {{ @X = {570+spacing*c}; @Y = {138+r*40}; @W = {spacing-5}; @Cap {{ Text: "{label}"; }} }}\n'
    for i,(action,caption) in enumerate([("Hold","Drag"),("Middle","Middle"),("WheelUp","Scroll +"),("WheelDown","Scroll -")]):
        result+=f'      @Key #{action} {{ @X = {570+84*i}; @Y = 422; @W = 79; @Cap #{action}Caption {{ Text: "{caption}"; }} }}\n'
    return result+'    }\n'


def link_plate():
    return STYLE+"""
    @Line { @X = 32; @Y = 90; @W = 854; @Size = 17; Text: "A Link Plate shares one device. Fit a Data Cable to connect it to the network."; }
    Group { Anchor: (Left: 26, Top: 151, Width: 876, Height: 108); Background: #11292c; }
    @Line #Mount { @X = 48; @Y = 171; @W = 590; @Color = #ffe6c1; }
    @Line #Address { @X = 48; @Y = 208; @W = 590; @Color = #74f6d4; }
    @Key #Share0 { @X = 658; @Y = 188; @W = 214; @Cap #Toggle { Text: "Hide"; } }
    Group { Anchor: (Left: 26, Top: 269, Width: 876, Height: 108); Background: #11292c; }
    @Line #CableState { @X = 48; @Y = 289; @W = 590; @Color = #ffe6c1; }
    @Line { @X = 48; @Y = 326; @W = 590; Text: "Fit or take one Data Cable from your inventory."; }
    @Key #Cable { @X = 658; @Y = 306; @W = 214; @Cap #CableLabel { Text: "Fit cable"; } }
    @Line { @X = 48; @Y = 421; @W = 590; Text: "Take the plate to leave the cable and its connections in place."; }
    @Key #Unclip { @X = 658; @Y = 416; @W = 214; @Cap { Text: "Take plate"; } }
    @Line #Notice { @X = 48; @Y = 500; @W = 802; @Color = #f2bb77; }
  }
}
"""


def link_port():
    ui=STYLE+"""
    @Line { @X = 28; @Y = 68; @W = 854; @Size = 17; Text: "Choose which attached devices other computers can use."; }
    @Line { @X = 28; @Y = 96; @W = 858; Text: "Sides are relative to the copper socket at the front. Hidden faces still carry network messages."; }
"""
    for x,label in ((46,"FACE"),(164,"DEVICE"),(380,"NETWORK NAME"),(646,"ACCESS")):
        ui+=f'    @Line {{ @X = {x}; @Y = 142; @W = 180; @Color = #f2bb77; Text: "{label}"; }}\n'
    for i,label in enumerate(("Bottom","Top","Back","Front","Left","Right")):
        y=172+59*i
        ui+=f"""
    Group {{ Anchor: (Left: 26, Top: {y}, Width: 876, Height: 54); Background: #11292c; }}
    @Line {{ @X = 46; @Y = {y+16}; @W = 104; @Color = #ffe6c1; Text: "{label}"; }}
    @Line #Device{i} {{ @X = 164; @Y = {y+16}; @W = 204; }}
    @Line #Address{i} {{ @X = 380; @Y = {y+16}; @W = 252; @Color = #74f6d4; }}
    @Line #Sharing{i} {{ @X = 646; @Y = {y+16}; @W = 108; }}
    @Key #Share{i} {{ @X = 768; @Y = {y+10}; @W = 118; @Cap #Toggle{i} {{ Text: "Hide"; }} }}
"""
    return ui+'    @Line { @X = 28; @Y = 548; @W = 858; @Color = #f2bb77; Text: "Use peripherals on a connected Terminal to check the devices it can reach."; }\n  }\n}\n'


def radio_page():
    ui=STYLE+"""
    Group { Anchor: (Left: 26, Top: 70, Width: 308, Height: 334); Background: #11292c; }
    Group #Local { Visible: false; Anchor: (Left: 116, Top: 90, Width: 128, Height: 128); Background: "Glyph/Radio.png"; }
    Group #Rift { Visible: false; Anchor: (Left: 116, Top: 90, Width: 128, Height: 128); Background: "Glyph/Rift_Radio.png"; }
    @Line { @X = 49; @Y = 239; @W = 260; @Color = #f2bb77; Text: "RANGE"; }
    @Line #Range { @X = 49; @Y = 266; @W = 263; @H = 28; @Size = 21; @Color = #fff0d9; }
    @Line #Position { @X = 49; @Y = 308; @W = 263; }
    @Line #Connected { @X = 49; @Y = 352; @W = 263; @Color = #74f6d4; }
    @Line { @X = 362; @Y = 78; @W = 328; @Color = #f2bb77; Text: "OPEN CHANNELS"; }
    @Line #PageNumber { @X = 710; @Y = 78; @W = 96; }
    @Key #Previous { @X = 797; @Y = 72; @W = 48; Visible: false; @Cap { Text: "<"; } }
    @Key #Next { @X = 854; @Y = 72; @W = 48; Visible: false; @Cap { Text: ">"; } }
"""
    for i in range(16):
        x=362+137*(i%4)
        y=121+73*(i//4)
        ui+=f"""
    Group {{ Anchor: (Left: {x}, Top: {y}, Width: 129, Height: 64); Background: #152124;
      Group #Lamp{i} {{ Visible: false; Anchor: (Left: 15, Top: 28, Width: 8, Height: 8); Background: #59f8d4; }}
      @Line #Channel{i} {{ @X = 38; @Y = 17; @W = 84; @H = 30; @Size = 20; }}
    }}
"""
    return ui+"""
    Group { Anchor: (Left: 26, Top: 428, Width: 876, Height: 1); Background: #80583e; }
    @Line { @X = 32; @Y = 447; @W = 847; @Color = #f2bb77; Text: "CONNECT TWO COMPUTERS"; }
    @Line { @X = 32; @Y = 476; @W = 857; @Size = 16; Text: "Place a radio next to each Terminal. They talk directly. Run peripherals to find the side."; }
    @Line #Reach { @X = 32; @Y = 506; @W = 857; @Size = 16; }
    @Line { @X = 32; @Y = 539; @W = 851; @Size = 16; @Color = #74f6d4; Text: "Run help modems for a first message. Open the receiving channel before sending."; }
  }
}
"""


def recipe_page():
    ui=STYLE+"""
    @Field #Search { @X = 26; @Y = 65; @W = 354; PlaceholderText: "Find a recipe, item or ingredient"; MaxLength: 64; }
    @Key #Found { @X = 402; @Y = 65; @W = 120; @Cap #FoundLabel {} }
    @Key #Bench { @X = 530; @Y = 65; @W = 135; @Cap #BenchLabel {} }
    @Key #Cargo { @X = 673; @Y = 65; @W = 105; @Cap #CargoLabel {} }
    @Key #Alerts { @X = 786; @Y = 65; @W = 116; @Cap #AlertsLabel {} }
    Group { Anchor: (Left: 402, Top: 115, Width: 500, Height: 415); Background: #0e2325; }
    Group { Anchor: (Left: 402, Top: 115, Width: 500, Height: 3); Background: #b26530; }
    @Line #Empty { @X = 422; @Y = 290; @W = 461; Visible: false; Text: "No recipes here. Clear the search or try another filter."; }
    Group #Details { Visible: false; LayoutMode: Full;
      Anchor: (Left: 402, Top: 118, Width: 500, Height: 412);
      @Line #Kind { @X = 20; @Y = 13; @W = 308; @Color = #efb06b; }
      @Line #Status { @X = 366; @Y = 13; @W = 110; @Color = #59f8d4; }
"""+wells(20,47)+wells(20,160,4)+"""
      @Tray #Result { @X = 20; @Y = 47; }
      @Line #Product { @X = 84; @Y = 43; @W = 390; @H = 28; @Size = 20; @Color = #ffe6c1; }
      @Line #Yield { @X = 84; @Y = 73; @W = 390; @Color = #7fe5d2; }
      Group { Anchor: (Left: 20, Top: 111, Width: 460, Height: 1); Background: #336066; }
      @Line { @X = 20; @Y = 128; @W = 210; @Color = #efb06b; Text: "MATERIALS"; }
      @Tray #Bill { @X = 20; @Y = 160; @W = 208; @N = 4; }
      @Line #Ingredient0 { @X = 246; @Y = 124; @W = 235; }
      @Line #Ingredient1 { @X = 246; @Y = 149; @W = 235; }
      @Line #Ingredient2 { @X = 246; @Y = 174; @W = 235; }
      @Line #Ingredient3 { @X = 246; @Y = 199; @W = 235; }
      Group { Anchor: (Left: 20, Top: 235, Width: 460, Height: 1); Background: #336066; }
      @Line #Note0 { @X = 20; @Y = 253; @W = 460; }
      @Line #Note1 { @X = 20; @Y = 284; @W = 460; }
      @Line #Note2 { @X = 20; @Y = 315; @W = 460; }
      @Line #Identifier { @X = 20; @Y = 366; @W = 460; @Color = #84b8b0; }
      @Key #Refit { @X = 294; @Y = 358; @W = 184; Visible: false; @Cap { Text: "Refit at Workbench"; } }
    }
    @Key #Previous { @X = 26; @Y = 496; @W = 101; @Cap { Text: "Previous"; } }
    @Line #Page { @X = 155; @Y = 502; @W = 120; @Color = #ffe6c1; }
    @Key #Next { @X = 279; @Y = 496; @W = 101; @Cap { Text: "Next"; } }
    @Line { @X = 26; @Y = 548; @W = 875; @Color = #b3cec8; Text: "Teal marks show discoveries. Carry parts to find recipes. You can craft from a preview at any time."; }
"""
    for i in range(8):
        ui+=f"""
    @Key #Row{i} {{ @X = 26; @Y = {115+i*47}; @W = 354; Visible: false;
      Group #Mark{i} {{ Visible: false; Anchor: (Left: 6, Top: 6, Width: 4, Height: 22); Background: #59f8d4; }}
      @Line #Name{i} {{ @X = 18; @Y = 6; @W = 320; @Color = #fff0d9; }}
    }}
"""
    return ui+"  }\n}\n"


def sign_page():
    ui=STYLE+"""
    @Line { @X = 60; @Y = 94; @W = 341; @Color = #efba7b; Text: "EDIT MESSAGE"; }
    @Line { @X = 502; @Y = 94; @W = 345; @Color = #efba7b; Text: "ON THE SIGN"; }
    Group { Anchor: (Left: 488, Top: 145, Width: 390, Height: 242); Background: #ce783f; }
    Group { Anchor: (Left: 494, Top: 151, Width: 378, Height: 230); Background: #0b2121; }
    Group { Anchor: (Left: 657, Top: 382, Width: 52, Height: 5); Background: #73f9dc; }
"""
    for i in range(4):
        ui+=f"""
    @Line {{ @X = 62; @Y = {165+i*59}; @W = 32; Text: "{i+1}"; }}
    @Field #Line{i} {{ @X = 92; @Y = {159+i*59}; @W = 325; MaxLength: 15; }}
    Group {{ Anchor: (Left: 500, Top: {180+i*46}, Width: 366, Height: 34);
      Label #Written{i} {{ Style: (FontSize: 23, TextColor: #e2fff7, HorizontalAlignment: Center, VerticalAlignment: Center); }}
    }}
"""
    return ui+"""
    @Line { @X = 60; @Y = 425; @W = 804; Text: "Up to 15 characters per line. A Rover can write a message with turtle.place(text)."; }
    @Key #Write { @X = 60; @Y = 486; @W = 168; @Cap { Text: "Write sign"; } }
    @Key #Restore { @X = 242; @Y = 486; @W = 175; @Cap { Text: "Reload"; } }
    @Line #Reply { @X = 491; @Y = 491; @W = 395; @Color = #74f6d4; }
  }
}
"""


def held_pocket():
    """Readable while in motion. The shell clears the hotbar and does not catch mouse events."""
    ui=STYLE[STYLE.index("@Character ="):STYLE.index("@Field =")]+"""
Group {
  HitTestVisible: false;
  LayoutMode: Full;
  Group {
    Anchor: (Right: 34, Bottom: 146, Width: 270, Height: 364);
    LayoutMode: Full;
    Group { Anchor: (Left: 5, Top: 7, Width: 265, Height: 357); Background: #100e18(0.68); }
    Group { Anchor: (Left: 0, Top: 0, Width: 266, Height: 359); Background: #352935; }
    Group #Rim { Anchor: (Left: 3, Top: 3, Width: 260, Height: 349); Background: #ead1b8; }
    Group #Case { Anchor: (Left: 5, Top: 6, Width: 258, Height: 349); Background: #a78c7c; }
    Group { Anchor: (Left: 9, Top: 10, Width: 248, Height: 336); Background: #4b3332; }
    Group { Anchor: (Left: 10, Top: 12, Width: 246, Height: 334); Background: #1c1824; }
    Group { Anchor: (Left: 21, Top: 325, Width: 12, Height: 12); Background: #16615f; }
    Group { Anchor: (Left: 22, Top: 326, Width: 10, Height: 9); Background: #25e8c7; }
    Group { Anchor: (Left: 22, Top: 326, Width: 5, Height: 4); Background: #c4fff6; }
    Label #Caption {
      Anchor: (Left: 45, Top: 319, Width: 198, Height: 23);
      Style: (FontSize: 14, RenderBold: true, TextColor: #ffedcc, VerticalAlignment: Center, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 9);
    }
"""
    for x in (0,246):
        for y in (0,340):
            for inset,w,h,colour in ((0,20,18,"#713620"),(1,18,14,"#c86527"),(1,18,4,"#ffbd69"),(3,7,2,"#ffe7a8")):
                ui+=f"    Group {{ Anchor: (Left: {x+inset}, Top: {y+inset}, Width: {w}, Height: {h}); Background: {colour}; }}\n"
    return ui+characters(11,26,20,16,234,300,18)+"  }\n}\n"


def alphabet(root):
    """The 0.8.3 client reads PatchStyle.Area as Padding. Send individual masks for live tinting."""
    for code in range(256):
        pixels=np.full((18,12,4),255,dtype=np.uint8)
        pixels[:,:,3]=np.repeat(np.repeat(bitmap(code),2,axis=0),2,axis=1)*255
        save_png(pixels,root/f"Glyph/Font/{code}.png")


def layout(root):
    alphabet(root)
    hud=root.parent.parent/"Hud/Infinite"
    hud.mkdir(parents=True,exist_ok=True)
    (hud/"Glyph_Pocket.ui").write_text(held_pocket(),encoding="utf-8",newline="\n")
    slot = px.fill(48,48,px.CARBON,4)
    px.border(slot,px.COPPER,0,0,47,47,1,1,3,3)
    save_png(slot,root/"Glyph/Slot.png")
    (root/"Glyph_Recipes.ui").write_text(recipe_page(),encoding="utf-8",newline="\n")
    (root/"Glyph_Reader.ui").write_text(reader(),encoding="utf-8",newline="\n")
    (root/"Glyph_Frame.ui").write_text(reader(True),encoding="utf-8",newline="\n")
    (root/"Glyph_Port.ui").write_text(link_port(),encoding="utf-8",newline="\n")
    (root/"Glyph_Radio.ui").write_text(radio_page(),encoding="utf-8",newline="\n")
    (root/"Glyph_Plate.ui").write_text(link_plate(),encoding="utf-8",newline="\n")
    cable=link_port().replace("Choose which attached devices other computers can use.",
        "Choose the machine face to fit a Link Plate from your inventory.")
    cable=cable.replace("Sides are relative to the copper socket at the front. Hidden faces still carry network messages.",
        "The cable stays in place. Its other faces can still connect to nearby cables and ports.")
    for i,side in enumerate(("Down","Up","North","South","West","East")):
        cable=cable.replace(f"@Cap #Toggle{i} {{",f"Visible: false; @Cap #Toggle{i} {{")
        cable=cable.replace('Text: "'+("Bottom","Top","Back","Front","Left","Right")[i]+'";','Text: "'+side+'";')
    (root/"Glyph_Cable.ui").write_text(cable,encoding="utf-8",newline="\n")
    (root/"Glyph_Sign.ui").write_text(sign_page(),encoding="utf-8",newline="\n")
    ui=STYLE+BAYS.replace('Text: "DEVICE"', 'Text: "INK    /    1"')
    ui+=wells(26,190)+'      @Tray #Slot0 { @X = 26; @Y = 190; }\n'
    ui+='      @Line #InkName { @X = 106; @Y = 158; @W = 270; @Color = #efba7b; }\n'
    swatches=("e6f7ed","ffac4c","ef84df","86caff","ffdf68","95de55","ffa2b0","758487",
              "beccca","26ddd5","be8dfa","6888ed","b98265","50b968","fe756a","0b1216")
    for i,hexcode in enumerate(swatches):
        left,top=106+33*(i%8),187+31*(i//8)
        ui+=f"""      Button #Tint{i} {{
        Anchor: (Left: {left}, Top: {top}, Width: 28, Height: 26);
        Style: (Default: (Background: #{hexcode}), Hovered: (Background: #ffeedb), Pressed: (Background: #cd8a4a), Sounds: $C.@ButtonSounds);
        Group {{ Anchor: (Width: 21, Height: 19); Background: #{hexcode}; }}
      }}
"""
    for label,first,y in (("PAPER    /    2 - 7",1,260),("OUTPUT    /    8 - 13",7,360)):
        ui+=f'      @Line {{ @X = 26; @Y = {y}; @W = 360; @Color = #efba7b; Text: "{label}"; }}\n'
        ui+=wells(26,y+30,6,step=55)
        for i in range(6):
            ui+=f"      @Tray #Slot{first+i} {{ @X = {26+55*i}; @Y = {y+30}; }}\n"
    ui+='      @Line #PageStatus { @X = 26; @Y = 470; @W = 360; @Size = 17; @Color = #85ebd3; }\n'
    (root/"Glyph_Press.ui").write_text(ui+"    }\n  }\n}\n",encoding="utf-8",newline="\n")
    for kind in ("Computer","Display","Device"):
        ui = STYLE
        if kind in ("Computer","Device"):
            ui += '    Group #FinishSwatch { Anchor: (Left: 466, Top: 25, Width: 19, Height: 19); Background: #23212b; Visible: false; }\n'
        if kind=="Computer":
            ui += EDITOR
            ui += characters(0,51,19,38,500,361)+characters(11,26,20,38,500,380)
            for i in range(20):
                ui += f"      @Line #Row{i} {{ @X = 38; @Y = {68+i*19}; @H = 19; @Size = 15; }}\n"
            ui += keyboard()
            ui += "    Group #Pointer { LayoutMode: Full; Visible: false;\n"
            for i in range(1020):
                x,y=i%51,i//51
                left=38+(x*500+50)//51
                width=38+((x+1)*500+50)//51-left
                ui+=f"      Button #Cell{i} {{ Anchor: (Left: {left}, Top: {68+y*19}, Width: {width}, Height: 19); }}\n"
            ui += "    }\n"
            ui += "    }\n"
        if kind=="Display":
            ui += "    Group { Anchor: (Left: 26, Top: 66, Width: 876, Height: 484); Background: #081b1d; }\n"
            for scale in range(1,11):
                ui += characters(scale,58//scale,24//scale,29,870,480)
            for cols,rows in panel_shapes():
                ui += characters(cols*32+rows,cols,rows,29,870,480)
            for i in range(24):
                ui += f"    @Line #Row{i} {{ @X = 36; @Y = {68+i*20}; @H = 20; @Size = 17; @W = 856; }}\n"
            for row in range(24):
                for col in range(58):
                    ui += f"    Button #Touch{row*58+col} {{ Anchor: (Left: {29+15*col}, Top: {68+20*row}, Width: 15, Height: 20); }}\n"
            ui += '    @Line #Hint { @X = 26; @Y = 556; @W = 848; @Color = #f2bb77; }\n'
        else:
            ui += BAYS
            if kind=="Device":
                ui += '      @Line #DiskName { @X = 26; @Y = 272; @W = 350; @Size = 18; @Color = #ffeecc; }\n'
                ui += '      @Line #DiskInk { @X = 26; @Y = 313; @W = 350; @Size = 16; @Color = #85ebd3; }\n'
                ui += '      @Key #DyeDisk { @X = 26; @Y = 361; @W = 164; Visible: false; @Cap { Text: "Dye Disk"; } }\n'
            if kind=="Computer":
                ui += '      @Key #Refit { @X = 252; @Y = 198; @W = 122; Visible: false; @Cap { Text: "Refit"; } }\n'
                ui += '      @Line #Selected { @X = 26; @Y = 428; @W = 345; @Color = #78efd4; }\n'
                for i in range(16):
                    ui += f"      Group #Focus{i} {{ Anchor: (Left: {23+55*(i%4)}, Top: {195+55*(i//4)}, Width: 54, Height: 54); Background: #78efd4; Visible: false; }}\n"
            ui+=wells(26,198,4,4,55) if kind=="Computer" else wells(26,198)
            for i in range(16):
                ui += f"      @Tray #Slot{i} {{ @X = {26+55*(i%4)}; @Y = {198+55*(i//4)}; Visible: false; }}\n"
            ui += "    }\n"
        page=ui+"  }\n}\n"
        if kind=="Computer": page=workbench(page)
        (root / ("Glyph_"+kind+".ui")).write_text(page,encoding="utf-8",newline="\n")
        if kind=="Computer":
            (root/"Glyph_Station.ui").write_text(station_page(),encoding="utf-8",newline="\n")
            (root/"Glyph_PocketStation.ui").write_text(station_page(pocket=True),encoding="utf-8",newline="\n")
            (root/"Glyph_Prompt.ui").write_text(prompt_page(),encoding="utf-8",newline="\n")
            (root/"Glyph_PocketPrompt.ui").write_text(prompt_page(pocket=True),encoding="utf-8",newline="\n")
            (root/"Glyph_Glass.ui").write_text(prompt_page(hidden=True),encoding="utf-8",newline="\n")
            (root/"Glyph_Document.ui").write_text(document_page(),encoding="utf-8",newline="\n")
