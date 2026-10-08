// Makes the Lucidchart clipboard fixtures (parity/fixtures/lucid-*.clip.json): the HTML Lucidchart writes on
// copy, a span whose data-lucid-content is the chart's objects as JSON. The samples have only the properties the
// converter reads (a chart has hundreds).
//   node parity/fixtures/make-lucid.mjs [name]
import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));

const escapeHtml = s => s.replace(/&/g, '&amp;').replace(/"/g, '&quot;').replace(/</g, '&lt;').replace(/>/g, '&gt;');

export function lucidHtml(objects, elements = {}) {
  const content = JSON.stringify({Objects: objects, Elements: elements});
  return `<meta charset="utf-8"><span data-lucid-type="application/vnd.lucid.chart.objects" data-lucid-content="${escapeHtml(content)}">text</span>`;
}

let z = 0;
export const resetZ = () => { z = 0; };
const text = (t, m = []) => ({t, m});

// A block: id, class, bounding box and the properties it has.
export function block(id, cls, x, y, w, h, props = {}) {
  return {id: String(id), Action: {Action: 'CreateBlock', Class: cls, Properties: {BoundingBox: {x, y, w, h}, ZOrder: ++z, ...props}}};
}

// A line between two points or blocks: ends {Block, LinkX, LinkY} or {x, y}.
export function line(id, e1, e2, props = {}) {
  return {id: String(id), Action: {Action: 'CreateLine', Class: 'LineBlock', Properties: {Endpoint1: {Style: 'None', ...e1}, Endpoint2: {Style: 'Arrow', ...e2}, ZOrder: ++z, ...props}}};
}

export function group(id, members) {
  return {id: String(id), Action: {Action: 'CrGr', Properties: {Members: Object.fromEntries(members.map(m => [String(m), 1])), ZOrder: ++z}}};
}

// A generator: an object that makes others of the data it carries (a timeline, an org chart, ...).
export function generator(id, cls, x, y, w, h, props = {}, data = {}) {
  return {id: String(id), Action: {Action: 'NoOp'}, IsGenerator: true,
    GeneratorData: {p: {ClassName: cls, BoundingBox: {x, y, w, h}, ZOrder: ++z, ...props}, ...data}};
}

// An activity (a container of the BPMN diagrams): id, bounding box and the properties it has.
export function activity(id, x, y, w, h, props = {}) {
  return {id: String(id), Action: {Action: 'cva', Properties: {BoundingBox: {x, y, w, h}, ZOrder: ++z, ...props}}};
}

export function save(name, objects, elements = {}) {
  fs.writeFileSync(path.join(here, `${name}.clip.json`), JSON.stringify({text: '', html: lucidHtml(objects, elements)}, null, 1));
}

export {text};

const which = process.argv[2];
const want = name => !which || which === name;

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  if (want('lucid-kinds')) {
    resetZ();
    save('lucid-kinds', [
      block(1, 'DefaultCodeBlock', 0, 0, 400, 150, {Text: text('let a = 1;\nreturn a;'), CodeLanguage: 'JavaScript'}),
      block(2, 'DefaultCodeBlock', 500, 0, 300, 100, {Text: text('plain\nwords'), CodeLanguage: 'PlainText', CodeLineNumbers: false}),
      block(3, 'DividerBlock', 0, 200, 300, 10, {LineColor: '#ff0000ff'}),
      block(4, 'DividerBlock', 400, 200, 10, 200, {StrokeStyle: 'dashed'}),
      block(5, 'YouTubeVideoBlock', 600, 200, 300, 200, {VideoId: 'abc123', VideoSource: 'youtube'}),
      block(6, 'YouTubeVideoBlock', 1000, 200, 300, 200, {VideoId: 'a b', VideoSource: 'youtube', FillColor: '#ffffffff'}),
      block(7, 'CalloutSquareBlock', 0, 500, 240, 100, {FillColor: '#fff2ccff', LineColor: '#000000ff', Text: text('Callout')}),
      block(8, 'ImageSearchBlock2', 400, 500, 200, 200, {ImageFillProps: {url: 'https://example.com/a.png'}}),
      block(9, 'RectangleBlock', 700, 500, 200, 200, {FillColor: {url: 'https://example.com/b.png'}, Text: text('img')})
    ]);
  }
  if (want('lucid-icons')) {
    // What the reference makes of these is the app icon: it has no library of icons to find them in.
    resetZ();
    save('lucid-icons', [
      block(1, 'fpBedKing', 0, 0, 80, 60, {}),
      block(2, 'AmazonEC2AWS2019', 200, 0, 60, 60, {Text: text('Compute node')}),
      block(3, 'VirtualMachineAzure2019', 400, 0, 60, 60, {}),
      block(4, 'GCPComputeEngineIcon', 600, 0, 60, 60, {Title: text('Engine')}),
      block(5, 'Image_network_zzzunknown', 800, 0, 60, 60, {}),
      block(6, 'SFAAccountIconBlock', 1000, 0, 60, 60, {Text: text('Acme')})
    ]);
  }
  if (want('lucid-pools')) {
    resetZ();
    save('lucid-pools', [
      block(1, 'UMLMultiLanePoolBlock', 0, 0, 500, 400, {
        PrimaryLane: [100, 200, 200], PrimaryLaneTextAreaIds: ['a', 'b', 'c'], a: text('Customer'), b: text('Sales'), c: text('Shipping'),
        SecondaryLane: [100, 150, 150], SecondaryLaneTextAreaIds: ['x', 'y', 'z'], x: text('Phase 1'), y: text('Phase 2'), z: text('Phase 3'),
        PrimaryLaneTitleHeight: 40, SecondaryLaneTitleHeight: 60, FloatingTitle: text('Process'), LineColor: '#3f51b5ff', FillColor: '#e8eaf6ff'
      }),
      block(2, 'ProcessBlock', 140, 120, 80, 40, {Text: text('Step')}),
      block(3, 'UMLMultiLanePoolBlock', 0, 500, 400, 200, {IsPrimaryLaneVertical: false, PrimaryLane: [100, 100], PrimaryLaneTextAreaIds: ['a', 'b'], a: text('Top'), b: text('Bottom'), PrimaryLaneTitleHeight: 30, ShowPrimaryLaneHeader: true})
    ]);
  }
  if (want('lucid-generated')) {
    resetZ();
    save('lucid-generated', [
      generator(1, 'TimelineGenerator', 0, 0, 600, 200, {TimelineStart: '2024-01-29T00:00:00.000Z', TimelineEnd: '2024-02-04T00:00:00.000Z', TimelineUnits: 'days'}),
      generator(2, 'TimelineGenerator', 0, 300, 700, 150, {TimelineStart: '2024-01-01T00:00:00.000Z', TimelineEnd: '2024-12-31T00:00:00.000Z', TimelineUnits: 'quarters', TimelineWidth: 500, Location: {x: 0, y: 330}}),
      activity(3, 0, 600, 300, 200, {Title: 'Review', FillColor: '#fff2ccff', LineColor: '#bf9000ff'}),
      block(4, 'ProcessBlock', 40, 650, 80, 40, {Text: text('Check')})
    ]);
  }
  if (want('lucid-mindmap')) {
    resetZ();
    const items = {
      k1: {Id: 'root', Text: 'Central idea', ParentId: null},
      k2: {Id: 'a', Text: 'Branch A', ParentId: 'root'},
      k3: {Id: 'b', Text: 'Branch B', ParentId: 'root'},
      k4: {Id: 'a1', Text: 'Leaf A1', ParentId: 'a'},
      k5: {Id: 'b1', Text: 'Leaf B1', ParentId: 'b'}
    };
    save('lucid-mindmap', [
      generator(1, 'IntelligentMindMapGenerator', 0, 0, 400, 300, {Location: {x: 300, y: 200}, 'TreeLoc-"b"': 1}, {
        cs: [
          {id: 'items', s: {Fields: [{Name: 'Id'}, {Name: 'Text'}, {Name: 'ParentId'}]}, is: items},
          {id: 'items_s', is: {'["x","a"]': {o: 2}, '["x","b"]': {o: 1}, '["x","root"]': {o: 0}}}
        ],
        cm: {g: {Items: {id: 'items'}}}
      })
    ]);
  }
  if (want('lucid-orgchart')) {
    resetZ();
    const person = (k, name, title, boss) => ({t: 'tree', k, f: {'018__Name__': name, '018__Title__': title}, ie: boss ? [{nf: boss}] : []});
    save('lucid-orgchart', [
      generator(1, 'OrgChart2018', 0, 0, 900, 400, {
        FieldNames: ['018__Name__', '018__Title__'],
        BlockItemDefaultStyle: {props: {FillColor: '#e3f2fdff', LineColor: '#1565c0ff'}, text: [['t_018__Name__', {bold: true}]]},
        EdgeItemDefaultStyle: {props: {LineColor: '#1565c0ff'}},
        LayoutSettings: {NodeSpacing: {SiblingSeparation: 30, LevelSeparation: 120, NeighborSeparation: 50}}
      }, {gs: {Items: {n: [
        person('p1', 'Alice', 'CEO', null),
        person('p2', 'Bob', 'CTO', 'p1'),
        person('p3', 'Carol', 'CFO', 'p1'),
        person('p4', 'Dan', 'Engineer', 'p2'),
        person('p5', 'Erin', 'Engineer', 'p2'),
        person('p6', 'Frank', 'Founder', null)
      ]}}})
    ]);
  }
  if (want('lucid-containers')) {
    resetZ();
    const team = (k, name) => ({t: 'team', k, f: {'__Name__': name}, ie: []});
    const member = (k, name, of) => ({t: 'person', k, f: {'__Name__': name}, ie: of ? [{nf: of}] : []});
    save('lucid-containers', [
      generator(1, 'ContainerView', 0, 0, 900, 500, {
        ContainerStructureIds: ['team'], FieldNames: ['__Name__'], GeneratorLayoutOptions: {containerColumns: 2},
        BlockItemDefaultStyle: {props: {FillColor: '#fff9c4ff', LineColor: '#f9a825ff'}},
        BlockContainerDefaultStyle: {props: {FillColor: '#f5f5f5ff', LineColor: '#9e9e9eff'}}
      }, {gs: {Items: {n: [
        team('t1', 'Alpha'), team('t2', 'Beta'), team('t3', 'Gamma'),
        member('m1', 'Ann', 't1'), member('m2', 'Ben', 't1'), member('m3', 'Cat', 't2'), member('m4', 'Drew', null)
      ]}}})
    ]);
  }
  if (want('lucid-matrix')) {
    resetZ();
    const item = (keyvalue, value, prop) => ({keyvalue, value, groupingproperty: {dict: {value: prop}}});
    const cs = [
      {id: 'items', s: {Fields: [{Name: 'keyvalue'}, {Name: 'value'}]}, is: {
        a: item('k1', 'Backend', 'Team'), b: item('k2', 'Frontend', 'Team'), c: item('k3', 'Plan', 'Phase'), d: item('k4', 'Build', 'Phase')}},
      {id: 'sources', s: {Fields: [{Name: 'SourceKey'}, {Name: 'Field'}, {Name: 'Value'}]}, is: {
        e1: {SourceKey: 'b1', Field: 'Team', Value: 'Backend'}, e2: {SourceKey: 'b1', Field: 'Phase', Value: 'Plan'},
        e3: {SourceKey: 'b2', Field: 'Team', Value: 'Backend'}, e4: {SourceKey: 'b2', Field: 'Phase', Value: 'Build'},
        e5: {SourceKey: 'b3', Field: 'Team', Value: 'Frontend'}, e6: {SourceKey: 'b3', Field: 'Phase', Value: 'Plan'},
        e7: {SourceKey: 'b4', Field: 'Team', Value: 'Frontend'}, e8: {SourceKey: 'b4', Field: 'Phase', Value: 'Build'}}}
    ];
    const grapht = [{p: {Type: 'RowsGraph', GroupByProperties: [{value: 'Team'}, {value: 'Phase'}], GroupedNodesTypeByGroupingProperty: []}}];
    const cell = (id, x, y, text) => ({id, Action: 'CreateBlock', Class: 'ProcessBlock', Properties: {BoundingBox: {x, y, w: 100, h: 60}, Text: {t: text, m: []}}});
    save('lucid-matrix', [
      generator(1, 'DynamicMatrixGenerator', 0, 0, 700, 500, {DynamicMatrixOrganizerLineColor: '#7986cbff'}, {
        cs, grapht,
        acs: [cell('b1', 200, 100, 'One'), cell('b2', 450, 100, 'Two'), cell('b3', 200, 300, 'Three'), cell('b4', 450, 300, 'Four')]
      }),
      generator(2, 'DynamicMatrixGenerator', 0, 700, 700, 300, {}, {cs, grapht})
    ]);
  }
  if (want('lucid-mockup')) {
    resetZ();
    const t = x => text(x);
    save('lucid-mockup', [
      block(1, 'UI2ButtonBlock', 0, 0, 100, 40, {Text: t('Save')}),
      block(2, 'UI2TextInputBlock', 150, 0, 200, 40, {Text: t('Name')}),
      block(3, 'UI2SearchBlock', 400, 0, 200, 40, {Search: t('Find')}),
      block(4, 'UI2SelectBlock', 650, 0, 200, 40, {Selected: t('Pick one')}),
      block(5, 'UI2CheckBoxBlock', 0, 100, 150, 90, {Options: 3, Option_1: t('One'), Option_2: t('Two'), Option_3: t('Three'), Selected: {2: true}}),
      block(6, 'UI2RadioBlock', 200, 100, 150, 90, {Options: 2, Option_1: t('Yes'), Option_2: t('No'), Selected: 2}),
      block(7, 'UI2HorizontalCheckBoxBlock', 400, 100, 300, 30, {Options: 3, Option_1: t('A'), Option_2: t('B'), Option_3: t('C'), Selected: {1: true}}),
      block(8, 'UI2HSliderBlock', 0, 250, 200, 24, {ScrollVal: 0.3}),
      block(9, 'UI2VSliderBlock', 250, 250, 24, 100, {ScrollVal: 0.3}),
      block(10, 'UI2ProgressBarBlock', 300, 250, 200, 20, {ScrollVal: 0.7}),
      block(11, 'UI2ButtonBarBlock', 0, 400, 300, 40, {Buttons: 3, Button_1: t('Day'), Button_2: t('Week'), Button_3: t('Month'), Selected: 2}),
      block(12, 'UI2VerticalButtonBarBlock', 350, 400, 83.7, 120, {Buttons: 3, Button_1: t('Day'), Button_2: t('Week'), Button_3: t('Month'), Selected: 1}),
      block(13, 'UI2TabBarContainerBlock', 500, 400, 300, 200, {Tabs: 3, Tab_1: t('Home'), Tab_2: t('About'), Tab_3: t('Contact'), Selected: 1}),
      block(14, 'UI2LinkBarBlock', 0, 600, 300, 30, {Links: 3, Link_1: t('Home'), Link_2: t('Docs'), Link_3: t('Blog')}),
      block(15, 'UI2BreadCrumbsBlock', 350, 600, 300, 30, {Links: 3, Link_1: t('Home'), Link_2: t('Docs'), Link_3: t('Page')}),
      block(16, 'UI2MenuBarBlock', 700, 600, 300, 30, {Buttons: 3, MenuItem_1: t('File'), MenuItem_2: t('Edit'), MenuItem_3: t('View'), Selected: 1}),
      block(17, 'UI2HScrollBlock', 0, 700, 200, 20, {ScrollVal: 0.5}),
      block(18, 'UI2TooltipSquareBlock', 250, 700, 150, 50, {Tip: t('Hint')}),
      block(19, 'UI2CalloutBlock', 450, 700, 150, 80, {Txt: t('Look here')}),
    ]);
  }
  if (want('lucid-mockup2')) {
    resetZ();
    const t = x => text(x);
    save('lucid-mockup2', [
      block(1, 'UI2TableBlock', 0, 0, 300, 120, {Cell_0_0: t('Name'), Cell_0_1: t('Age'), Cell_1_0: t('Ann'), Cell_1_1: t('31'), Cell_2_0: t('[x] Done'), Cell_2_1: t('( ) Open')}),
      block(2, 'UI2TableBlock', 350, 0, 300, 120, {}),
      block(3, 'UI2CalendarBlock', 700, 0, 450, 250, {Month: t('March 2024'), Sundays: {t: '1\n8\n15'}, Monday: {t: '2\n9\n16'}, Tuedays: {t: '3\n10\n17'}, Wednesdays: {t: '4\n11\n18'}, Thursdays: {t: '5\n12\n19'}, Fridays: {t: '6\n13\n20'}, Saturdays: {t: '7\n14\n21'}}),
      block(5, 'UI2AlertBlock', 0, 300, 300, 150, {Title: t('Delete?'), Txt: t('This cannot be undone'), Buttons: 2, Button_1: t('Cancel'), Button_2: t('Delete')}),
      block(6, 'UI2DialogBlock', 350, 300, 300, 150, {Title: t('Dialog'), Text: t('Body')}),
      block(7, 'UI2BrowserBlock', 700, 300, 400, 300, {Title: t('Page'), URL: t('https://example.com')}),
      block(8, 'UI2WindowBlock', 0, 500, 300, 200, {Title: t('Window')}),
      block(9, 'UI2ContextMenuBlock', 350, 500, 200, 150, {Data: 'Open\n=\nx Checked,Ctrl+C\no Chosen\n-Disabled-'}),
      block(10, 'UI2TreePaneBlock', 600, 650, 200, 150, {Data: 'f Folder\n_ file one\n_ [x] done\n[+] closed'}),
      block(11, 'UI2AccordionBlock', 850, 650, 200, 150, {Panels: 2, Panel_1: t('First'), Panel_2: t('Second'), Content_1: t('Body one'), Content_2: t('Body two'), Selected: 2}),
      block(12, 'AndroidListItems', 0, 750, 200, 120, {Items: 2, Item_1: t('Alpha'), Item_2: t('Beta'), Header: t('Letters')}),
      block(13, 'UI2ImageBlock', 250, 750, 150, 100, {Text: t('Photo')}),
      block(14, 'UI2VideoBlock', 450, 750, 150, 100, {}),
      block(15, 'UI2MapBlock', 650, 750, 150, 100, {Text: t('Map')}),
      block(16, 'UI2AudioBlock', 850, 750, 150, 60, {}),
      block(17, 'AndroidTextBlock', 1050, 750, 150, 40, {Label: t('Android text')}),
      block(18, 'UI2ElementBlock', 0, 900, 150, 60, {Text: t('Element')}),
      block(19, 'UI2AreaBlock', 200, 900, 150, 60, {}),
      block(20, 'UI2HorizontalSplitterBlock', 400, 900, 200, 10, {}),
      block(21, 'UI2VerticalSplitterBlock', 650, 900, 10, 100, {}),
      block(22, 'AndroidActionBar', 700, 900, 200, 40, {}),
      block(23, 'UI2ColorPickerBlock', 950, 900, 50, 50, {FillColor: '#ff0000ff'}),
      block(24, 'UI2CaptchaBlock', 1050, 900, 150, 50, {C0_Text: t('A'), A1_Text: t('B'), P2_Text: t('C'), T3_Text: t('D'), C4_Text: t('E'), H5_Text: t('F'), A6_Text: t('G')}),
      block(25, 'Image_ui_formatting_toolbar', 0, 1050, 200, 40, {}),
      block(26, 'UI2PlaybackControlsBlock', 250, 1050, 150, 40, {})
    ]);
  }
  if (want('lucid-mockup3')) {
    resetZ();
    const t = x => text(x);
    save('lucid-mockup3', [
      block(4, 'iOSBasicCell', 0, 1000, 300, 44, {text: t('Basic'), AccessoryIndicatorType: 'None'}),
      block(5, 'iOSSubtitleCell', 0, 1060, 300, 60, {text: t('Title'), subtext: t('Subtitle'), AccessoryIndicatorType: 'None'}),
      block(6, 'iOSRightDetailCell', 350, 1000, 300, 44, {text: t('Right'), subtext: t('Label'), AccessoryIndicatorType: 'None'}),
      block(7, 'iOSLeftDetailCell', 350, 1060, 300, 44, {text: t('Left'), subtext: t('Label'), AccessoryIndicatorType: 'None'}),
      block(8, 'iOSTableGroupedSectionBreak', 700, 1000, 300, 40, {text: t('Footer'), 'bottom-text': t('Header')}),
      block(9, 'iOSTablePlainHeaderFooter', 700, 1060, 300, 30, {text: t('Section')}),
      block(10, 'iOSButton', 1050, 1000, 100, 40, {Text: t('Go')}),
      block(11, 'iOSSegmentedControl', 0, 1200, 300, 30, {Tabs: 3, Tab_0: t('A'), Tab_1: t('B'), Tab_2: t('C'), Selected: 1}),
      block(12, 'iOSStepper', 350, 1200, 100, 30, {}),
      block(13, 'iOSToggle', 500, 1200, 50, 30, {ToggleOn: true}),
      block(14, 'iOSProgressBar', 600, 1200, 200, 10, {BarPosition: 0.4}),
      block(15, 'iOSSlider', 850, 1200, 200, 20, {BarPosition: 0.6}),
      block(16, 'iOSPageControls', 0, 1300, 100, 20, {Pages: 4, Selected: 2}),
      block(17, 'iOSSearchBar', 150, 1300, 250, 36, {Search: t('Search')}),
      block(18, 'iOSStatusBar', 450, 1300, 320, 20, {Text: t('9:41'), Carrier: t('Carrier')}),
      block(19, 'iOSNavBar', 0, 1400, 320, 44, {Title: t('Title'), LeftText: t('Back'), RightText: t('Edit'), ShowArrow: true}),
      block(20, 'iOSTabs', 400, 1400, 320, 70, {Tabs: 3, Tab_0: t('One'), Tab_1: t('Two'), Tab_2: t('Three'), Selected: 1}),
      block(21, 'iOSDatePicker', 800, 1400, 250, 120, {BoundingBox: {x: 800, y: 1400, w: 250, h: 120}, Columns: 3, Col1: 0, Col2: 100, Col3: 200, Option11: t('Mon'), Option12: t('Tue'), Option13: t('Wed'), Option14: t('Thu'), Option15: t('Fri')}),
      block(23, 'AndroidButton', 400, 1600, 100, 40, {Label: t('OK')}),
      block(24, 'AndroidToggle', 550, 1600, 60, 30, {Checked: true, LabelOn: t('On'), LabelOff: t('Off')}),
      block(25, 'AndroidTabs', 650, 1600, 300, 40, {Tabs: 2, Tab_0: t('X'), Tab_1: t('Y'), Selected: 1}),
      block(26, 'AndroidAlertDialog', 0, 1900, 300, 150, {DialogTitle: t('Alert'), DialogText: t('Careful'), Buttons: 2, Button_0: t('No'), Button_1: t('Yes')}),
      block(27, 'AndroidDateDialog', 350, 1900, 300, 150, {DialogTitle: t('Date'), Label_3: t('Mar'), Label_4: t('5'), Label_5: t('2024'), Buttons: 1, Button_0: t('Ok')})
    ]);
  }
  if (want('lucid-mockup4')) {
    resetZ();
    const t = x => text(x);
    save('lucid-mockup4', [
      block(1, 'AndroidDevice', 0, 0, 360, 640, {AndroidDeviceName: 'Phone'}),
      block(2, 'iOSDeviceiPhone6s', 500, 0, 437, 881, {}),
      block(3, 'iOSDeviceiPadLandscape', 1000, 0, 1310, 870, {}),
      block(4, 'UI2ButtonBlock', 100, 100, 100, 40, {Text: t('Inside')})
    ]);
  }
  if (want('lucid-tables')) {
    resetZ();
    const bold = (t) => text(t, [{s: 0, e: t.length, n: 'b', v: true}]);
    save('lucid-tables', [
      block(1, 'DefaultTableBlock', 0, 0, 300, 120, {
        RowHeights: [40, 40, 40], ColWidths: [100, 120, 80], TextAlign: 'left',
        'Cell_0,0': bold('Head'), 'Cell_0,1': text('Second'), 'Cell_0,2': text('Third'),
        'Cell_1,0': text('one\ntwo'), 'Cell_1,1': text('mid'), 'CellFill_1,1': '#ffcc00ff',
        'Cell_2,2': text('end', [{s: 0, e: 3, n: 'i', v: true}]), 'CellSize_2,1': {w: 2, h: 1}, 'Cell_2,1': text('wide'),
        BandedRows: true, BandedColor1: '#e0e0e0ff', BandedColor2: '#ffffffff'
      }),
      block(2, 'DefaultTableBlock', 400, 0, 200, 80, {RowHeights: [40, 40], ColWidths: [100, 100], FillColor: '#cfe2f3ff', 'Cell_0,0': text('x'), 'Cell_1,1': text('y')}),
      block(3, 'ERDEntityBlock', 0, 300, 240, 120, {Name: text('Person'), Field1: text('id'), Field2: text('name'), FieldOrder: [1, 2]}),
      block(4, 'ERDEntityBlock4', 300, 300, 300, 120, {Name: text('Order'), Key1: text('PK'), Field1: text('id'), Type1: text('int'), Key2: text('FK'), Field2: text('person'), Type2: text('int'), Column1: 40, Column2: 120}),
      block(5, 'UMLClassBlock', 700, 300, 200, 120, {Title: text('Class'), Attributes: 1, Text1: text('+ a: int'), Text2: text('+ run()')}),
      block(6, 'LegendBlockV2', 0, 600, 200, 120, {t_header: text('Legend'), ItemOrder: [1, 2], LegendItem_1: {Type: 'color', Value: '#ff0000ff', DefaultText: 'Red'}, LegendItem_2: {Type: 'color', Value: '#00ff00ff'}, LegendText_2: text('Green')}),
      block(7, 'TimelineBlock', 300, 600, 600, 60, {TimelineType: 'blockTimeline', FillColor: '#d9ead3ff', startDateText: text('Jan'), finishDateText: text('Dec'), tickMark_1: text('Mar'), tickMark_2: text('Jun'), tickMark_3: text('Sep')}),
      block(8, 'TimelineMilestoneBlock', 0, 800, 24, 24, {FillColor: '#ff0000ff', MilestoneText: text('Launch')}),
      block(9, 'LucidCardBlock', 300, 800, 240, 120, {FillColor: '#fff2ccff', LineColor: '#bf9000ff', Text: text('Card title\nbody text')}),
      block(10, 'LucidCardBlock', 600, 800, 240, 120, {FillColor: '#ffffffff', LineColor: '#000000ff', Text: text('White card')})
    ]);
  }
}
