import React, { useState, useEffect } from 'react';
import {
  Plus,
  Trash2,
  BookOpen,
  Search,
  Check,
  X,
  Eye,
  Loader2,
} from 'lucide-react';
import { api } from '../lib/api';
import { playEnter, playNotification, playFailed, playBack, playScroll } from '../lib/sound';
import { useToast } from '../components/ui/ToastProvider';
import { useEcosystem } from '../context/EcosystemContext';
import { PersonalNote } from '../types';
import { MarkdownRenderer } from '../components/ui/MarkdownRenderer';

export const NotesPage: React.FC = () => {
  const [notes, setNotes] = useState<PersonalNote[]>([]);

  const [searchQuery, setSearchQuery] = useState('');
  const [selectedTag, setSelectedTag] = useState<string>('');

  const [isNoteDrawerOpen, setIsNoteDrawerOpen] = useState(false);
  const [drawerMode, setDrawerMode] = useState<'create' | 'edit'>('create');
  const [editingNoteId, setEditingNoteId] = useState<string | null>(null);
  const [drawerTitle, setDrawerTitle] = useState('');
  const [drawerContent, setDrawerContent] = useState('');
  const [drawerTags, setDrawerTags] = useState('');
  const [showMarkdownPreview, setShowMarkdownPreview] = useState(false);
  const [isSavingNote, setIsSavingNote] = useState(false);

  const { push: toast } = useToast();
  const { workspaceRevision, bumpWorkspaceRevision } = useEcosystem();

  useEffect(() => {
    loadNotes();
  }, [workspaceRevision]);

  const loadNotes = async () => {
    try {
      const data = await api.getNotes();
      setNotes(data || []);
    } catch (err) {
      console.debug('Failed to load notes', err);
    }
  };

  const handleOpenCreateDrawer = () => {
    playEnter();
    setDrawerMode('create');
    setEditingNoteId(null);
    setDrawerTitle('');
    setDrawerContent('');
    setDrawerTags(selectedTag ? selectedTag : '');
    setShowMarkdownPreview(false);
    setIsNoteDrawerOpen(true);
  };

  const handleOpenEditDrawer = (note: PersonalNote) => {
    playScroll();
    setDrawerMode('edit');
    setEditingNoteId(note.note_id);
    setDrawerTitle(note.title);
    setDrawerContent(note.content);
    setDrawerTags((note.tags || []).join(', '));
    setShowMarkdownPreview(false);
    setIsNoteDrawerOpen(true);
  };

  const handleCloseDrawer = () => {
    playBack();
    setIsNoteDrawerOpen(false);
    setEditingNoteId(null);
  };

  const handleSaveNoteDrawer = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!drawerTitle.trim() || !drawerContent.trim() || isSavingNote) return;

    setIsSavingNote(true);
    playEnter();
    try {
      const tags = drawerTags
        .split(',')
        .map((t) => t.trim())
        .filter(Boolean);

      if (drawerMode === 'edit' && editingNoteId) {
        await api.updateNote(editingNoteId, {
          title: drawerTitle.trim(),
          content: drawerContent.trim(),
          tags,
        });
        toast('success', 'Note updated.');
      } else {
        await api.createNote({
          title: drawerTitle.trim(),
          content: drawerContent.trim(),
          tags,
        });
        toast('success', 'Note saved.');
      }

      playNotification();
      bumpWorkspaceRevision();
      setIsNoteDrawerOpen(false);
    } catch {
      playFailed();
      toast('error', 'Failed to save note.');
    } finally {
      setIsSavingNote(false);
    }
  };

  const handleDeleteNote = async (noteId: string) => {
    playBack();
    try {
      await api.deleteNote(noteId);
      toast('info', 'Note removed.');
      if (isNoteDrawerOpen && editingNoteId === noteId) {
        setIsNoteDrawerOpen(false);
      }
      bumpWorkspaceRevision();
    } catch {
      playFailed();
      toast('error', 'Failed to delete note.');
    }
  };

  const allTags = Array.from(new Set(notes.flatMap((n) => n.tags || [])));

  const filteredNotes = notes.filter((n) => {
    const q = searchQuery.toLowerCase().trim();
    const matchesSearch =
      !q ||
      n.title.toLowerCase().includes(q) ||
      n.content.toLowerCase().includes(q) ||
      (n.tags && n.tags.some((t) => t.toLowerCase().includes(q)));
    const matchesTag = !selectedTag || (n.tags && n.tags.includes(selectedTag));
    return matchesSearch && matchesTag;
  });

  return (
    <main className="mx-auto w-full max-w-6xl px-4 sm:px-6 py-6 sm:py-8 space-y-6">
      {/* Header Row */}
      <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-4">
        <div>
          <p className="text-xs font-mono font-medium text-stone-500 dark:text-stone-400">
            {notes.length} {notes.length === 1 ? 'note' : 'notes'}
          </p>
          <h1 className="font-display text-xl sm:text-2xl font-bold tracking-tight text-stone-900 dark:text-stone-50 mt-1">
            Notes
          </h1>
        </div>

        <button
          type="button"
          onClick={handleOpenCreateDrawer}
          className="focus-ring btn-primary self-start sm:self-auto"
        >
          <Plus className="h-3.5 w-3.5" />
          <span>New Note</span>
        </button>
      </div>

      {/* Search & Tag Filter Bar */}
      <div className="flex flex-col sm:flex-row items-stretch sm:items-center justify-between gap-3">
        <div className="relative flex-1 max-w-md">
          <Search className="w-3.5 h-3.5 text-stone-400 absolute left-3 top-1/2 -translate-y-1/2" />
          <input
            type="text"
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            placeholder="Search notes by keyword or tag..."
            className="box-panel w-full h-9 pl-9 pr-3.5 rounded-lg text-xs text-stone-900 dark:text-stone-100 placeholder:text-stone-400 focus:outline-none focus:border-cherry-flesh transition-colors"
          />
        </div>

        {allTags.length > 0 && (
          <div className="flex items-center gap-1.5 overflow-x-auto pb-0.5 sm:pb-0 shrink-0">
            <button
              type="button"
              onClick={() => setSelectedTag('')}
              className={`h-7 px-3 rounded-full text-xs font-medium transition-colors ${
                !selectedTag
                  ? 'bg-stone-900 text-white dark:bg-stone-100 dark:text-stone-900 font-semibold'
                  : 'bg-stone-100 dark:bg-[#222220] text-stone-600 dark:text-stone-400 hover:text-stone-900 dark:hover:text-stone-100'
              }`}
            >
              All ({notes.length})
            </button>
            {allTags.map((tag) => (
              <button
                key={tag}
                type="button"
                onClick={() => setSelectedTag(selectedTag === tag ? '' : tag)}
                className={`h-7 px-3 rounded-full text-xs font-medium transition-colors ${
                  selectedTag === tag
                    ? 'bg-cherry-flesh text-white font-semibold'
                    : 'bg-stone-100 dark:bg-[#222220] text-stone-600 dark:text-stone-300 hover:bg-stone-200/70 dark:hover:bg-[#2C2C29]'
                }`}
              >
                #{tag}
              </button>
            ))}
          </div>
        )}
      </div>

      {/* Notes Grid */}
      {filteredNotes.length === 0 ? (
        <div className="box-panel rounded-xl py-16 px-6 text-center space-y-2.5">
          <BookOpen className="h-6 w-6 text-stone-400 mx-auto" />
          <p className="text-xs text-stone-500 dark:text-stone-400">
            {searchQuery || selectedTag
              ? 'No notes match your active search or tag filter.'
              : 'No personal notes saved yet. Create your first note.'}
          </p>
          <button
            type="button"
            onClick={handleOpenCreateDrawer}
            className="text-xs font-semibold text-cherry-flesh hover:underline"
          >
            + Create a new note
          </button>
        </div>
      ) : (
        <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
          {filteredNotes.map((note) => (
            <div
              key={note.note_id}
              onClick={() => handleOpenEditDrawer(note)}
              className="box-panel rounded-xl p-4 hover:border-stone-300 dark:hover:border-[#42423D] transition-colors cursor-pointer flex flex-col justify-between gap-3 group"
            >
              <div className="space-y-2">
                <div className="flex items-start justify-between gap-2">
                  <h3 className="font-semibold text-sm text-stone-900 dark:text-stone-100 line-clamp-1">
                    {note.title}
                  </h3>
                  <button
                    type="button"
                    onClick={(e) => {
                      e.stopPropagation();
                      handleDeleteNote(note.note_id);
                    }}
                    className="h-6 w-6 flex items-center justify-center rounded-md opacity-0 group-hover:opacity-100 text-stone-400 hover:text-rose-500 hover:bg-rose-500/10 transition-opacity shrink-0"
                    title="Delete note"
                  >
                    <Trash2 className="h-3.5 w-3.5" />
                  </button>
                </div>

                <div className="text-xs text-stone-600 dark:text-stone-400 line-clamp-4 leading-relaxed">
                  <MarkdownRenderer content={note.content} variant="compact" />
                </div>
              </div>

              {(note.tags || []).length > 0 && (
                <div className="pt-3 border-t border-stone-100 dark:border-[#2A2A27] flex items-center gap-1.5 flex-wrap">
                  {(note.tags || []).map((t) => (
                    <span
                      key={t}
                      className="px-2 py-0.5 rounded-full text-[11px] font-mono bg-stone-100 dark:bg-[#252522] text-stone-600 dark:text-stone-400"
                    >
                      #{t}
                    </span>
                  ))}
                </div>
              )}
            </div>
          ))}
        </div>
      )}

      {/* Slide-Over Note Editor Drawer */}
      {isNoteDrawerOpen && (
        <>
          <div
            className="fixed inset-0 z-40 bg-black/50 transition-opacity animate-fade-in"
            onClick={handleCloseDrawer}
          />

          <aside
            className="fixed inset-y-0 right-0 z-50 w-full max-w-[480px] bg-white dark:bg-[#181816] border-l border-stone-200 dark:border-[#2C2C29] shadow-2xl flex flex-col justify-between"
            role="dialog"
            aria-modal="true"
            aria-label={drawerMode === 'edit' ? 'Edit Note' : 'New Note'}
          >
            <div className="px-5 py-4 border-b border-stone-200 dark:border-[#2C2C29] flex items-center justify-between">
              <h2 className="text-base font-bold text-stone-900 dark:text-stone-50">
                {drawerMode === 'edit' ? 'Edit Note' : 'New Note'}
              </h2>

              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => setShowMarkdownPreview((prev) => !prev)}
                  className={`flex items-center gap-1.5 h-8 px-2.5 rounded-lg text-xs font-semibold border transition-colors ${
                    showMarkdownPreview
                      ? 'bg-cherry-500/10 text-cherry-600 dark:text-cherry-300 border-cherry-500/30'
                      : 'bg-stone-50 dark:bg-[#222220] border-stone-200 dark:border-[#32322E] text-stone-600 dark:text-stone-300'
                  }`}
                  title="Toggle Markdown Preview"
                >
                  <Eye className="h-3.5 w-3.5" />
                  <span>Preview</span>
                </button>

                <button
                  type="button"
                  onClick={handleCloseDrawer}
                  className="h-8 w-8 flex items-center justify-center rounded-lg text-stone-400 hover:text-stone-700 dark:hover:text-stone-200 hover:bg-stone-100 dark:hover:bg-[#242421] transition-colors"
                >
                  <X className="h-4 w-4" />
                </button>
              </div>
            </div>

            <form onSubmit={handleSaveNoteDrawer} className="flex-1 flex flex-col overflow-hidden">
              <div className="flex-1 overflow-y-auto p-5 space-y-4">
                <div>
                  <label className="block text-[11px] font-semibold uppercase tracking-wider text-stone-500 dark:text-stone-400 mb-1.5">
                    Title
                  </label>
                  <input
                    type="text"
                    autoFocus
                    value={drawerTitle}
                    onChange={(e) => setDrawerTitle(e.target.value)}
                    placeholder="Note title..."
                    className="box-input w-full h-10 px-3.5 rounded-lg text-sm font-semibold focus:outline-none focus:border-cherry-flesh transition-colors"
                  />
                </div>

                <div className="flex-1 flex flex-col">
                  <label className="block text-[11px] font-semibold uppercase tracking-wider text-stone-500 dark:text-stone-400 mb-1.5">
                    Content
                  </label>
                  {showMarkdownPreview ? (
                    <div className="box-input min-h-[260px] p-3.5 rounded-lg overflow-y-auto text-xs leading-relaxed">
                      <MarkdownRenderer content={drawerContent || '_Empty_'} variant="default" />
                    </div>
                  ) : (
                    <textarea
                      rows={12}
                      value={drawerContent}
                      onChange={(e) => setDrawerContent(e.target.value)}
                      placeholder="Write in markdown..."
                      className="box-input w-full p-3.5 rounded-lg text-xs focus:outline-none focus:border-cherry-flesh resize-y font-sans leading-relaxed transition-colors"
                    />
                  )}
                </div>

                <div>
                  <label className="block text-[11px] font-semibold uppercase tracking-wider text-stone-500 dark:text-stone-400 mb-1.5">
                    Tags
                  </label>
                  <input
                    type="text"
                    value={drawerTags}
                    onChange={(e) => setDrawerTags(e.target.value)}
                    placeholder="architecture, diet, habits"
                    className="box-input w-full h-9 px-3.5 rounded-lg text-xs focus:outline-none focus:border-cherry-flesh transition-colors"
                  />
                </div>
              </div>

              <div className="px-5 py-4 border-t border-stone-200 dark:border-[#2C2C29] bg-stone-50/70 dark:bg-[#151514] flex items-center justify-between gap-3">
                {drawerMode === 'edit' && editingNoteId ? (
                  <button
                    type="button"
                    onClick={() => handleDeleteNote(editingNoteId)}
                    className="h-9 px-3 rounded-lg text-xs font-semibold text-stone-500 hover:text-rose-600 hover:bg-rose-500/10 transition-colors flex items-center gap-1.5"
                    title="Delete Note"
                  >
                    <Trash2 className="h-3.5 w-3.5" />
                    <span>Delete</span>
                  </button>
                ) : (
                  <div />
                )}

                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={handleCloseDrawer}
                    className="btn-secondary"
                  >
                    Cancel
                  </button>
                  <button
                    type="submit"
                    disabled={!drawerTitle.trim() || !drawerContent.trim() || isSavingNote}
                    className="btn-primary"
                  >
                    {isSavingNote ? (
                      <Loader2 className="h-3.5 w-3.5 animate-spin" />
                    ) : (
                      <Check className="h-3.5 w-3.5" />
                    )}
                    <span>{drawerMode === 'edit' ? 'Update Note' : 'Save Note'}</span>
                  </button>
                </div>
              </div>
            </form>
          </aside>
        </>
      )}
    </main>
  );
};
