'''Registers the A+ course configuration and submit directive used by the Test Course.'''
import toc_config
import aplus_nodes
from directives.meta import AplusMeta
from directives.submit import SubmitForm

def setup(app):

    # Register new settings.
    app.add_config_value('course_title', None, 'html')
    app.add_config_value('submit_title', "{config_title}", 'html')
    app.add_config_value('course_open_date', None, 'html')
    app.add_config_value('course_close_date', None, 'html')
    app.add_config_value('aplusmeta_substitutions', {}, 'html')
    app.add_config_value('questionnaire_default_submissions', 5, 'html')
    app.add_config_value('program_default_submissions', 10, 'html')
    app.add_config_value('default_min_group_size', 1, 'html')
    app.add_config_value('default_max_group_size', 1, 'html')
    app.add_config_value('default_late_date', None, 'html')
    app.add_config_value('default_late_penalty', 0.0, 'html')
    app.add_config_value('use_wide_column', True, 'html')
    app.add_config_value('append_content', [], 'html')
    app.add_config_value('override', {}, 'html')
    app.add_config_value('category_names', {}, 'html')
    app.add_config_value('categories', {}, 'html')
    app.add_config_value('static_host', None, 'html')
    app.add_config_value('ae_default_submissions', 0, 'html')
    app.add_config_value('skip_language_inconsistencies', False, 'html')
    app.add_config_value('allow_assistant_viewing', True, 'html')
    app.add_config_value('allow_assistant_grading', False, 'html')
    app.add_config_value('enable_rst_file_language_detection', True, 'html')
    app.add_config_value('course_head_urls', None, 'html')
    app.add_config_value('bootstrap_styled_topic_classes', 'dl-horizontal topic', 'html')
    app.add_config_value('acos_submit_base_url', 'http://172.21.0.2:3000', 'html')
    app.add_config_value('enable_doc_link_multilang_suffix_correction', False, 'html')
    app.add_config_value('enable_ref_link_multilang_suffix_correction', False, 'html')
    app.add_config_value('reveal_submission_feedback', None, 'html')
    app.add_config_value('reveal_model_solutions', None, 'html')
    app.add_config_value('enable_autosave', False, 'html')
    app.add_config_value('disable_duplicate_check', False, 'html')
    app.add_config_value('unprotected_paths', [], 'html')
    app.add_config_value('default_exercise_url', None, 'html')
    app.add_config_value('default_configure_url', None, 'html')
    app.add_config_value('course_configures', [], 'html')

    # Connect configuration generation to events.
    app.connect('builder-inited', toc_config.prepare)
    app.connect('source-read', toc_config.set_config_language_for_doc)
    app.connect('source-read', lambda app, docname, source:
                toc_config.add_lang_suffix_to_links(app, docname, source))
    app.connect('doctree-resolved', lambda app, doctree, docname:
                toc_config.set_config_language_for_doc(app, docname, None))
    app.connect('build-finished', toc_config.write)

    # Add node type that can describe HTML elements and store configurations.
    app.add_node(
        aplus_nodes.html,
        html=(aplus_nodes.visit_html, aplus_nodes.depart_html),
        latex=(aplus_nodes.visit_ignore, aplus_nodes.depart_ignore),
    )


    # The directive for injecting document meta data.
    app.add_node(
        aplus_nodes.aplusmeta,
        html=(aplus_nodes.visit_ignore, aplus_nodes.depart_ignore),
        latex=(aplus_nodes.visit_ignore, aplus_nodes.depart_ignore),
    )
    app.add_directive('aplusmeta', AplusMeta)

    app.add_directive('submit', SubmitForm)
